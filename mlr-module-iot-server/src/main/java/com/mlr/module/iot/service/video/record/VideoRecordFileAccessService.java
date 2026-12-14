package com.mlr.module.iot.service.video.record;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import cn.hutool.jwt.JWTUtil;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoZlmClient;
import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 单文件短期授权；媒体字节、HEAD 和 Range 由已启用文件鉴权的节点处理。 */
@Service
@RequiredArgsConstructor
public class VideoRecordFileAccessService {
    private static final String AUDIENCE = "video-record-file";
    private static final String PERMISSION = "iot:video-record:query";
    private static final int TOKEN_SECONDS = 120;
    private final VideoRecordMapper records;
    private final VideoMediaServerService nodes;
    private final VideoRuntimeProperties properties;
    private final VideoZlmClient media;
    private final PermissionCommonApi permissions;
    private Clock clock = Clock.systemUTC();
    private final Map<String, byte[]> covers = new java.util.LinkedHashMap<>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, byte[]> entry) { return size() > 32; }
    };

    /** 封面来自该录像文件；命中缓存前仍逐次核当前用户、租户及文件版本。 */
    public byte[] cover(Long recordId) {
        URI file = appContent(recordId);
        String token = UriComponentsBuilder.fromUri(file).build().getQueryParams().getFirst("token");
        var claims = JWTUtil.parseToken(token).getPayloads();
        String identity = claims.getLong("tenant") + ":" + recordId + ":" + claims.getStr("version");
        synchronized (covers) {
            byte[] previous = covers.get(identity);
            if (previous != null) return previous;
            byte[] image = media.recordCover(nodes.getMediaServer(claims.getLong("node")), file);
            if (image.length <= 524288) covers.put(identity, image);
            return image;
        }
    }

    public String issue(Long recordId) {
        return issue(recordId, false, null);
    }

    /** APP网关逐请求校验本人权限，内部令牌仅送可信媒体节点。 */
    public URI appContent(Long recordId) {
        return appContent(recordId, null);
    }

    public URI appContent(Long recordId, String expectedVersion) {
        return URI.create(issue(recordId, true, expectedVersion));
    }

    long requireCurrentQueryUser() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        requirePermission(userId);
        return userId;
    }

    ArchiveSource exactClipSource(Long recordId) {
        return exactClipSource(records.selectById(recordId));
    }

    ArchiveSource exactClipSource(VideoRecordDO row) {
        requireRecord(row, TenantContextHolder.getRequiredTenantId());
        VideoMediaServerDO node = nodes.getMediaServer(row.getMediaServerId());
        String file = recordFilePath(row, node);
        String root = canonicalPath(node.getRecordPath().replaceAll("/+$", ""));
        // 文件回调保存原生路径，拒绝把编码字符解释为另一个磁盘文件。
        if (!file.equals(row.getFilePath()) || !root.equals(node.getRecordPath().replaceAll("/+$", ""))) {
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        }
        String key = file.substring(root.length() + 1);
        if (key.length() > 512 || !key.endsWith(".mp4")
                || !key.matches("[A-Za-z0-9_.:-]+(?:/[A-Za-z0-9_.:-]+)*")) {
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        }
        return new ArchiveSource(row.getId(), node.getId(), root, key, row.getFileSize(), version(row, file));
    }

    record ArchiveSource(long recordId, long nodeId, String archiveRoot, String archiveKey, long sizeBytes,
                         String metadataVersion) {}

    /** Reuses the playback index and private node path checks without issuing a media token. */
    String appContentMetadataVersion(VideoRecordDO row) {
        requireRecord(row, TenantContextHolder.getRequiredTenantId());
        VideoMediaServerDO node = nodes.getMediaServer(row.getMediaServerId());
        appBase(node);
        key();
        return version(row, appFilePath(row, node));
    }

    private String issue(Long recordId, boolean appProxy, String expectedVersion) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        requirePermission(userId);
        VideoRecordDO row = records.selectById(recordId);
        requireRecord(row, tenantId);
        VideoMediaServerDO node = nodes.getMediaServer(row.getMediaServerId());
        URI base = appProxy ? appBase(node) : httpsBase(node);
        String path = appProxy ? appFilePath(row, node) : fileUrlPath(row, node);
        String version = version(row, path);
        if (expectedVersion != null && !version.equals(expectedVersion)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, ErrorCodeConstants.VIDEO_RECORD_METADATA_CHANGED_MESSAGE);
        }
        // 这里只核验，不自动改任意节点；未部署文件 Hook 的节点不能签发地址。
        media.verifyRecordFileHook(node);
        long now = clock.instant().getEpochSecond();
        String token = JWTUtil.createToken(Map.of(
                "aud", AUDIENCE, "sub", String.valueOf(row.getId()), "tenant", tenantId,
                "user", userId, "node", node.getId(), "path", path, "version", version,
                "iat", now, "exp", now + TOKEN_SECONDS, "appProxy", appProxy), key());
        return UriComponentsBuilder.fromUri(base).path(path).queryParam("token", token)
                .build().encode().toUriString();
    }

    /** 外层先验证可信节点回调；每次文件请求重新核对权限和当前索引，不缓存目录放行。 */
    public void authorize(Long nodeId, String path, String filePath, boolean directory, String token) {
        try {
            if (directory || token == null || token.length() > 8192) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            var jwt = JWTUtil.parseToken(token);
            if (!"HS256".equals(jwt.getHeader("alg")) || !JWTUtil.verify(token, key())
                    || !AUDIENCE.equals(jwt.getPayload("aud"))) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            var claims = jwt.getPayloads();
            Long tenantId = claims.getLong("tenant");
            Long userId = claims.getLong("user");
            Long expires = claims.getLong("exp");
            Long issued = claims.getLong("iat");
            long now = clock.instant().getEpochSecond();
            if (tenantId == null || tenantId <= 0 || userId == null || userId <= 0
                    || !Objects.equals(nodeId, claims.getLong("node"))
                    || expires == null || issued == null || issued > now || expires <= now
                    || expires - issued != TOKEN_SECONDS || expires > now + TOKEN_SECONDS)
                throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            Long recordId = Long.valueOf(String.valueOf(jwt.getPayload("sub")));
            IotTenantUtils.executeAndUnwrap(tenantId, () -> {
                requirePermission(userId);
                VideoRecordDO row = records.selectById(recordId);
                requireRecord(row, tenantId);
                if (!Objects.equals(nodeId, row.getMediaServerId())) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                VideoMediaServerDO node = nodes.getMediaServer(nodeId);
                boolean appProxy = Boolean.TRUE.equals(jwt.getPayload("appProxy"));
                if (appProxy) appBase(node); else httpsBase(node);
                String currentPath = appProxy ? appFilePath(row, node) : fileUrlPath(row, node);
                if (!currentPath.equals(canonicalPath(path)) || !currentPath.equals(jwt.getPayload("path"))
                        || !canonicalPath(row.getFilePath()).equals(canonicalPath(filePath))
                        || !version(row, currentPath).equals(jwt.getPayload("version")))
                    throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                return null;
            });
        } catch (RuntimeException ex) {
            // 不输出路径、令牌或远端配置，也不向媒体服务透出内部异常。
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        }
    }

    private void requirePermission(Long userId) {
        if (userId == null || userId <= 0
                || !Boolean.TRUE.equals(permissions.hasAnyPermissions(userId, PERMISSION).getCheckedData()))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
    }

    private void requireRecord(VideoRecordDO row, Long tenantId) {
        if (row == null || Boolean.TRUE.equals(row.getDeleted()) || !Objects.equals(tenantId, row.getTenantId()))
            throw exception(RECORD_NOT_EXISTS);
        // 持久下载切片尚缺最终封口和受控结果核验，索引存在不能提前开放文件。
        if (row.getExtra() != null && row.getExtra().containsKey("_record_task_id"))
            throw exception(VIDEO_RECORD_FILE_ACCESS_UNAVAILABLE);
        if (row.getEndTime() == null || row.getStartTime() == null || !row.getEndTime().isAfter(row.getStartTime())
                || row.getFileSize() == null || row.getFileSize() <= 0 || row.getDurationMs() == null || row.getDurationMs() <= 0
                || row.getMediaServerId() == null || row.getFilePath() == null)
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
    }

    private byte[] key() {
        String secret = properties.getHookSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) throw exception(VIDEO_RUNTIME_DISABLED);
        return secret.getBytes(StandardCharsets.UTF_8);
    }

    private URI httpsBase(VideoMediaServerDO node) {
        String configured = properties.getRecordFileBaseUrls().get(node.getId());
        if (configured == null || configured.isBlank()
                || !properties.getRecordFileIngressVerifiedNodes().contains(node.getId()))
            throw exception(VIDEO_RECORD_FILE_ACCESS_UNAVAILABLE);
        // 同版本 ZLM 的 HEAD 不进入文件 Hook，不能按节点端口推导未经全方法验收的入口。
        URI base = URI.create(configured.replaceAll("/+$", ""));
        if (!"https".equals(base.getScheme()) || base.getHost() == null || base.getRawUserInfo() != null
                || base.getRawQuery() != null || base.getRawFragment() != null)
            throw exception(INVALID_ARGUMENT);
        if (!base.getPath().isEmpty()) canonicalPath(base.getPath());
        return base;
    }

    private URI appBase(VideoMediaServerDO node) {
        if (!properties.getRecordFileAppProxyNodes().contains(node.getId()) || node.getApiHost() == null
                || node.getApiPort() == null || node.getApiPort() < 1 || node.getApiPort() > 65535)
            throw exception(VIDEO_RECORD_FILE_ACCESS_UNAVAILABLE);
        return UriComponentsBuilder.newInstance().scheme("http").host(node.getApiHost()).port(node.getApiPort()).build().toUri();
    }

    private String appFilePath(VideoRecordDO row, VideoMediaServerDO node) {
        String file = recordFilePath(row, node);
        String prefix = properties.getRecordFileAppProxyPrefixes().get(node.getId());
        if (prefix == null || prefix.isBlank()) throw exception(VIDEO_RECORD_FILE_ACCESS_UNAVAILABLE);
        String root = canonicalPath(node.getRecordPath().replaceAll("/+$", ""));
        return canonicalPath(prefix.replaceAll("/+$", "") + file.substring(root.length()));
    }

    private String recordFilePath(VideoRecordDO row, VideoMediaServerDO node) {
        String configuredRoot = node.getRecordPath();
        if (configuredRoot == null || configuredRoot.isBlank())
            throw exception(VIDEO_RECORD_FILE_ACCESS_UNAVAILABLE);
        String root = canonicalPath(configuredRoot.replaceAll("/+$", ""));
        String file = canonicalPath(row.getFilePath());
        if (!file.startsWith(root + "/") || !file.toLowerCase(Locale.ROOT).endsWith(".mp4"))
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        return file;
    }

    private String fileUrlPath(VideoRecordDO row, VideoMediaServerDO node) {
        // 回调URL与实际文件路径分别核验；APP私网转发只使用已校验的实际文件与明确虚拟目录。
        String file = recordFilePath(row, node);
        String root = canonicalPath(node.getRecordPath().replaceAll("/+$", ""));
        Object saved = row.getExtra() == null ? null : row.getExtra().get("url");
        String path;
        if (saved instanceof String text && !text.isBlank()) {
            if (URI.create(text).isAbsolute()) throw exception(INVALID_ARGUMENT);
            path = canonicalPath(text.startsWith("/") ? text : "/" + text);
        } else {
            path = canonicalPath(file.substring(root.length()));
        }
        if (!path.toLowerCase(Locale.ROOT).endsWith(".mp4")) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        return path;
    }

    /** 解码一次后拒绝歧义路径，不通过删除点段来把非法路径改成合法路径。 */
    static String canonicalPath(String value) {
        if (value == null || value.isBlank() || value.length() > 4096 || !value.startsWith("/") || value.startsWith("//"))
            throw exception(INVALID_ARGUMENT);
        URI uri = URI.create(value);
        if (uri.isAbsolute() || uri.getRawAuthority() != null || uri.getRawQuery() != null || uri.getRawFragment() != null)
            throw exception(INVALID_ARGUMENT);
        String path = uri.getPath();
        if (path == null || path.contains("\\") || path.contains("%") || path.contains("//")
                || path.chars().anyMatch(character -> character < 32 || character == 127)) throw exception(INVALID_ARGUMENT);
        for (String segment : path.split("/"))
            if (".".equals(segment) || "..".equals(segment)) throw exception(INVALID_ARGUMENT);
        return path;
    }

    private String version(VideoRecordDO row, String path) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            List<String> fields = List.of(row.getTenantId().toString(), row.getId().toString(),
                    Objects.toString(row.getChannelId(), ""), row.getMediaServerId().toString(),
                    Objects.toString(row.getApp(), ""), Objects.toString(row.getStream(), ""), path,
                    canonicalPath(row.getFilePath()), row.getFileSize().toString(), row.getStartTime().toString(),
                    row.getEndTime().toString(), row.getDurationMs().toString());
            for (String field : fields) {
                byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ErrorCodeConstants.VIDEO_RECORD_FILE_ACCESS_SERVICE_VERSION_MESSAGE, ex);
        }
    }
}
