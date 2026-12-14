package com.mlr.module.iot.service.video.snapshot;

import cn.hutool.jwt.JWTUtil;
import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.mysql.video.alarm.VideoAlarmMapper;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import jakarta.annotation.Resource;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 完整文件地址原样返回；历史文件编号继续经短授权入口读取，服务凭据不出后端。 */
@Service
public class VideoSnapshotAccess {
    public static final String PATH = "/admin-api/iot/video/snapshot/image";
    @Resource private VideoRuntimeProperties properties;
    @Resource private PermissionCommonApi permissions;
    @Resource private VideoChannelMapper channels;
    @Resource private VideoAlarmMapper alarms;
    @Resource private VideoSnapshotFiles files;
    @Resource private com.mlr.framework.tenant.core.service.TenantFrameworkService tenants;
    @Value("${mlr.iot.video.snapshot-public-base-url:}") private String publicBase;

    private static String permission(String kind) {
        return switch (kind) {
            case "CHANNEL" -> "iot:video-channel:preview";
            case "ALARM" -> "iot:video-alarm:query";
            default -> throw new SecurityException("截图访问凭据无效");
        };
    }

    public String url(String reference, String kind, Long resourceId) {
        if (reference == null || reference.isBlank()) return null;
        // 新截图保存文件服务返回的永久地址；历史文件编号保留原读取兼容。
        if (!reference.startsWith(VideoSnapshotFiles.PREFIX)) return reference;
        Long user = SecurityFrameworkUtils.getLoginUserId();
        Long tenant = TenantContextHolder.getRequiredTenantId();
        if (user == null || !Boolean.TRUE.equals(permissions.hasAnyPermissions(user, permission(kind)).getCheckedData())) return null;
        URI base = URI.create(publicBase);
        if (!java.util.Set.of("http", "https").contains(base.getScheme()) || base.getHost() == null
                || base.getUserInfo() != null || base.getQuery() != null || base.getFragment() != null
                || properties.getHookSecret() == null || properties.getHookSecret().isBlank())
            throw new IllegalStateException("截图访问入口尚未配置");
        String id = UUID.fromString(reference.substring(VideoSnapshotFiles.PREFIX.length())).toString();
        String token = JWTUtil.createToken(Map.of("aud", "iot-video-snapshot", "tenant", tenant,
                "user", user, "kind", kind, "resource", resourceId, "file", id,
                "exp", System.currentTimeMillis() / 1000 + properties.getPlayTokenSeconds()),
                properties.getHookSecret().getBytes(StandardCharsets.UTF_8));
        return publicBase.replaceAll("/+$", "") + PATH + "?token=" + token;
    }

    public byte[] read(String token) {
        final cn.hutool.jwt.JWT jwt;
        final Long tenant, user, resource;
        final String kind;
        final UUID id;
        try {
            if (token == null || token.length() > 4096 || properties.getHookSecret() == null
                    || properties.getHookSecret().isBlank()) throw new SecurityException();
            jwt = JWTUtil.parseToken(token);
            Long exp = jwt.getPayloads().getLong("exp");
            if (!"HS256".equals(jwt.getHeader("alg")) || !JWTUtil.verify(token, properties.getHookSecret().getBytes(StandardCharsets.UTF_8))
                    || !"iot-video-snapshot".equals(jwt.getPayload("aud")) || exp == null || exp <= System.currentTimeMillis() / 1000)
                throw new SecurityException();
            tenant = jwt.getPayloads().getLong("tenant"); user = jwt.getPayloads().getLong("user");
            resource = jwt.getPayloads().getLong("resource"); kind = jwt.getPayloads().getStr("kind");
            id = UUID.fromString(jwt.getPayloads().getStr("file"));
            if (tenant == null || tenant <= 0 || user == null || user <= 0 || resource == null || resource <= 0) throw new SecurityException();
            permission(kind);
        } catch (RuntimeException ex) { throw new SecurityException("截图访问凭据已失效"); }
        byte[] result = VideoRuntimeActor.run(tenant, () -> {
            try { tenants.validTenant(tenant); }
            catch (com.mlr.framework.common.exception.ServiceException ex) { return null; }
            if (!Boolean.TRUE.equals(permissions.hasAnyPermissions(user, permission(kind)).getCheckedData()))
                return null;
            var row = "CHANNEL".equals(kind) ? channels.selectById(resource) : alarms.selectById(resource);
            if (row == null || Boolean.TRUE.equals(row.getDeleted()) || !Objects.equals(tenant, row.getTenantId()))
                return null;
            return files.content(tenant, id);
        });
        if (result == null) throw new SecurityException("暂无截图查看权限或监控不存在");
        return result;
    }
}
