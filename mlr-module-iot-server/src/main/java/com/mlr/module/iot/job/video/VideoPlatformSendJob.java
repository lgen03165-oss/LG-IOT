package com.mlr.module.iot.job.video;

import com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 级联推流推进。
 *
 * <p>上级点播时本地流往往还没就绪，受理时只登记待发；由本任务在流就绪后调用媒体节点发流并给上级 200。
 * 已在发流的那些，本地流断掉时由本任务向上级发 BYE 并停发，避免上级一直等着收不到的流。
 *
 * <p>登记保存在 Redis，多实例共享；按操作号加锁，同一路推流只会被一个实例推进。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class VideoPlatformSendJob {

    private final VideoRuntimeProperties properties;
    private final VideoRuntimeStore store;
    private final VideoPlatformRuntimeService runtime;

    @Scheduled(fixedDelay = 1000)
    public void execute() {
        if (!properties.isEnabled() || !properties.isPlatformEnabled()) return;
        if (properties.getPlatformGatewayId() == null || properties.getPlatformGatewayId().isBlank())
            return;
        // 上级推来的音频到了就转给设备。
        for (VideoOperation receive : runtime.receiveOperations(null)) {
            try {
                VideoRuntimeActor.run(
                        receive.getTenantId(),
                        () -> {
                            runtime.driveReceive(receive);
                            return null;
                        });
            } catch (RuntimeException ex) {
                log.warn("[execute][级联收流{}转发失败]", receive.getId(), ex);
            }
        }
        for (VideoOperation operation : runtime.cascadeOperations(null)) {
            try {
                store.locked(
                        operation.getId(),
                        () -> {
                            VideoOperation current = store.get(operation.getId());
                            if (current == null || current.terminal()) return null;
                            VideoRuntimeActor.run(
                                    current.getTenantId(),
                                    () -> {
                                        runtime.driveSend(current);
                                        return null;
                                    });
                            return null;
                        });
            } catch (RuntimeException ex) {
                log.warn("[execute][级联推流{}推进失败]", operation.getId(), ex);
            }
        }
    }
}
