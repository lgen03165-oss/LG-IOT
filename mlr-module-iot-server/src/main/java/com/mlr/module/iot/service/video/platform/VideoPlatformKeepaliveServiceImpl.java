package com.mlr.module.iot.service.video.platform;

import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformDO;
import com.mlr.module.iot.dal.mysql.video.platform.VideoPlatformMapper;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;

import lombok.extern.slf4j.Slf4j;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 级联注册与保活。
 *
 * <p>启用的上级平台按注册有效期提前续注册，并按保活周期发保活；连续保活失败超过配置次数即判为失联，
 * 失联后重新发起注册而不是继续保活，避免上级重启后本平台一直显示在线却收不到请求。
 */
@Service
@Validated
@Slf4j
public class VideoPlatformKeepaliveServiceImpl implements VideoPlatformKeepaliveService {

    /** 注册有效期剩余不足这个比例时提前续注册。 */
    private static final double RENEW_RATIO = 0.5;

    @Resource
    private VideoRuntimeProperties properties;
    @Resource
    private VideoRuntimeStore store;
    @Resource
    private VideoPlatformMapper platformMapper;
    @Resource
    private VideoPlatformRuntimeService runtime;

    @Override
    public void maintainPlatforms() {
        if (!properties.isEnabled() || !properties.isPlatformEnabled()) {
            return;
        }
        if (properties.getPlatformGatewayId() == null || properties.getPlatformGatewayId().isBlank()) {
            return;
        }
        List<VideoPlatformDO> platforms =
                IotTenantUtils.executeIgnoreAndUnwrap(platformMapper::selectEnabledList);
        LocalDateTime now = LocalDateTime.now();
        for (VideoPlatformDO platform : platforms) {
            try {
                store.locked(
                        "platform:" + platform.getId(),
                        () -> {
                            VideoRuntimeActor.run(
                                    platform.getTenantId(),
                                    () -> {
                                        drive(platform, now);
                                        return null;
                                    });
                            return null;
                        });
            } catch (RuntimeException ex) {
                log.warn("[execute][上级平台{}注册或保活失败]", platform.getId());
            }
        }
    }

    /** 未注册或注册将到期就注册；已在线按周期保活，保活超时判失联。 */
    private void drive(VideoPlatformDO platform, LocalDateTime now) {
        int expires = platform.getExpires() == null ? 3600 : platform.getExpires();
        int keepalive = platform.getKeepaliveInterval() == null ? 60 : platform.getKeepaliveInterval();
        int tolerance = platform.getKeepaliveTimeoutCount() == null ? 3 : platform.getKeepaliveTimeoutCount();
        boolean online = Boolean.TRUE.equals(platform.getOnline());
        LocalDateTime lastRegister = platform.getLastRegisterTime();
        if (!online
                || lastRegister == null
                || lastRegister.plusSeconds((long) (expires * RENEW_RATIO)).isBefore(now)) {
            runtime.register(platform);
            return;
        }
        LocalDateTime lastKeepalive =
                platform.getLastKeepaliveTime() == null ? lastRegister : platform.getLastKeepaliveTime();
        if (lastKeepalive.plusSeconds((long) keepalive * tolerance).isBefore(now)) {
            log.warn("[drive][上级平台{}保活超时，重新注册]", platform.getServerGbId());
            runtime.register(platform);
            return;
        }
        if (lastKeepalive.plusSeconds(keepalive).isBefore(now)) {
            runtime.keepalive(platform);
        }
    }
}
