package com.mlr.module.iot.service.video.device;

import com.mlr.framework.datapermission.core.annotation.DataPermission;
import com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRule;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.core.video.VideoSipCommand;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;

import lombok.extern.slf4j.Slf4j;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 设备订阅续订任务。
 *
 * <p>目录、告警、移动位置三类订阅都有有效期，到期不续订设备就会停止上报。这里对在线设备按配置的周期
 * 提前续订；周期改为 0 时下发退订。多实例部署时用设备级跨实例锁串行化，避免重复下发。
 */
@Service
@Validated
@Slf4j
public class VideoSubscriptionRenewalServiceImpl implements VideoSubscriptionRenewalService {

    /** 到期前多少秒开始续订，避免临界点漏报。 */
    private static final int RENEW_AHEAD_SECONDS = 20;

    @Resource
    private VideoRuntimeProperties properties;
    @Resource
    private VideoRuntimeService runtime;
    @Resource
    private VideoRuntimeStore store;
    @Resource
    private VideoDeviceMapper devices;

    @Override
    // 仅内部定时入口按已保存的计划或设备配置执行。系统身份没有部门，逐项恢复原租户后仍受租户隔离。
    @DataPermission(excludeRules = DeptDataPermissionRule.class)
    public void renewSubscriptions() {
        if (!properties.isEnabled()) {
            return;
        }
        List<VideoDeviceDO> candidates =
                IotTenantUtils.executeIgnoreAndUnwrap(
                        () ->
                                devices.selectList(
                                        new LambdaQueryWrapperX<VideoDeviceDO>()
                                                .eq(VideoDeviceDO::getOnline, true)));
        LocalDateTime deadline = LocalDateTime.now().plusSeconds(RENEW_AHEAD_SECONDS);
        for (VideoDeviceDO device : candidates) {
            try {
                store.locked(
                        "subscribe:" + device.getId(),
                        () -> {
                            VideoRuntimeActor.run(
                                    device.getTenantId(),
                                    () -> {
                                        VideoDeviceDO current = devices.selectById(device.getId());
                                        if (current == null || !device.getTenantId().equals(current.getTenantId())
                                                || !Boolean.TRUE.equals(current.getOnline())) {
                                            return null;
                                        }
                                        refresh(
                                                current,
                                                VideoSipCommand.Type.SUBSCRIBE_CATALOG,
                                                current.getCatalogSubscribeInterval(),
                                                current.getCatalogSubscribeExpireTime(),
                                                deadline);
                                        refresh(
                                                current,
                                                VideoSipCommand.Type.SUBSCRIBE_ALARM,
                                                current.getAlarmSubscribeInterval(),
                                                current.getAlarmSubscribeExpireTime(),
                                                deadline);
                                        refresh(
                                                current,
                                                VideoSipCommand.Type.SUBSCRIBE_POSITION,
                                                current.getMobilePositionSubscribeInterval(),
                                                current.getMobilePositionSubscribeExpireTime(),
                                                deadline);
                                        return null;
                                    });
                            return null;
                        });
            } catch (RuntimeException ex) {
                log.warn("[execute][设备{}订阅续订失败]", device.getId());
            }
        }
    }

    /** 周期大于 0 且订阅即将到期就续订；周期为 0 且仍有订阅则退订。 */
    private void refresh(
            VideoDeviceDO device,
            VideoSipCommand.Type type,
            Integer interval,
            LocalDateTime expireTime,
            LocalDateTime deadline) {
        int seconds = interval == null ? 0 : interval;
        if (seconds > 0) {
            if (expireTime != null && expireTime.isAfter(deadline)) {
                return;
            }
            runtime.subscribe(device, type, seconds);
            return;
        }
        if (expireTime != null) {
            runtime.subscribe(device, type, 0);
        }
    }
}
