package com.mlr.module.iot.service.video.alarm;

import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.security.core.service.SecurityFrameworkService;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.config.TenantProperties;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmConfigRespVO;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmConfigSaveReqVO;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmSettingsRespVO;
import com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmConfigDO;
import com.mlr.module.iot.dal.mysql.video.alarm.VideoAlarmConfigMapper;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import jakarta.annotation.Resource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.util.List;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception0;
import static com.mlr.module.system.enums.permission.RoleCodeEnum.SUPER_ADMIN;
import static com.mlr.module.system.enums.permission.RoleCodeEnum.TENANT_ADMIN;

/** 每次读取两条主键记录，保存后所有实例从下一条设备事件开始生效。 */
@Service
@Validated
public class VideoAlarmConfigServiceImpl implements VideoAlarmConfigService {
    private static final long PLATFORM = 0L;

    @Resource private VideoAlarmConfigMapper mapper;
    @Resource private VideoRuntimeProperties runtime;
    @Resource private TenantProperties tenants;
    @Resource private SecurityFrameworkService security;

    private long tenantId() {
        long id = TenantContextHolder.getRequiredTenantId();
        if (id <= PLATFORM) throw new AccessDeniedException("缺少有效租户");
        return id;
    }

    private boolean platformAdmin() {
        var user = SecurityFrameworkUtils.getLoginUser();
        // 访问其他租户时不得借当前上下文获得平台权限。
        return user != null && tenants.getPlatformTenantId().equals(user.getTenantId())
                && tenants.getPlatformTenantId().equals(tenantId()) && security.hasRole(SUPER_ADMIN.getCode());
    }

    @Override
    public VideoAlarmSettingsRespVO getSettings() {
        var settings = currentPolicy();
        settings.setPlatformEditable(platformAdmin());
        return settings;
    }

    @Override
    public VideoAlarmSettingsRespVO currentPolicy() {
        long tenant = tenantId();
        var settings = new VideoAlarmSettingsRespVO();
        // 未保存过的环境继续遵循部署开关；租户默认放行并继承平台保留天数。
        settings.setPlatform(defaults(runtime.isStoreSipAlarm(), Math.max(0, runtime.getAlarmKeepDays())));
        settings.setTenant(defaults(true, null));
        for (var row : mapper.selectByIds(List.of(PLATFORM, tenant))) {
            var config = BeanUtils.toBean(row, VideoAlarmConfigRespVO.class);
            if (row.getScopeId() == PLATFORM) settings.setPlatform(config);
            if (row.getScopeId() == tenant) settings.setTenant(config);
        }
        return settings;
    }

    private VideoAlarmConfigRespVO defaults(boolean enabled, Integer days) {
        var config = new VideoAlarmConfigRespVO();
        config.setEnabled(enabled);
        config.setSnapshotEnabled(true);
        config.setKeepDays(days);
        config.setPullOnAlarm(false);
        config.setAlarmRecording(false);
        config.setBeforeSeconds(10);
        config.setAfterSeconds(10);
        config.setSourcePriority("CLOUD_FIRST");
        config.setRevision(0L);
        return config;
    }

    @Override
    public void update(boolean platform, VideoAlarmConfigSaveReqVO request) {
        Long user = SecurityFrameworkUtils.getLoginUserId();
        if (user == null || (platform ? !platformAdmin()
                : !security.hasAnyRoles(SUPER_ADMIN.getCode(), TENANT_ADMIN.getCode()))) {
            throw new AccessDeniedException("无权修改该范围的告警配置");
        }
        if (platform && request.getKeepDays() == null) throw exception0(400, "请填写平台记录保留天数");
        var row = BeanUtils.toBean(request, VideoAlarmConfigDO.class);
        // 媒体负载仅由当前租户选择。旧客户端遗漏的字段由条件写入保留。
        if (platform) {
            row.setPullOnAlarm(null);
            row.setAlarmRecording(null);
            row.setBeforeSeconds(null);
            row.setAfterSeconds(null);
            row.setSourcePriority(null);
        } else if (Boolean.TRUE.equals(row.getAlarmRecording())
                && !security.hasPermission("iot:video-record:collect")) {
            throw new AccessDeniedException("开启告警录像需要云录像管理权限");
        }
        row.setScopeId(platform ? PLATFORM : tenantId());
        // 通过单条条件写入保证并发安全，权限检查在写入前完成。
        if (mapper.saveIfCurrent(row, user.toString()) != 1) {
            throw exception0(409, "配置已被其他管理员修改，请重新打开告警配置");
        }
    }
}
