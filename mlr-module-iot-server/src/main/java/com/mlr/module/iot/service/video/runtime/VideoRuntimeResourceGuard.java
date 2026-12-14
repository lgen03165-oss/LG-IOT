package com.mlr.module.iot.service.video.runtime;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerSaveReqVO;

import lombok.RequiredArgsConstructor;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 资源变更与会话创建的跨实例互斥。
 *
 * <p>设备、通道属于租户，用租户级锁；媒体节点是平台共享资源，用平台级锁，并且引用检查必须跨租户，
 * 否则别的租户仍有会话时节点会被删掉。锁覆盖数据库事务提交，存在未清理会话时拒绝删除。
 */
@Aspect
@Component
@Order(0)
@RequiredArgsConstructor
public class VideoRuntimeResourceGuard {

    private static final String PLATFORM_LOCK_KEY = "resource-management:platform";

    private final VideoRuntimeStore store;
    private final VideoRuntimeProperties properties;

    @Around(
            "execution(*"
                + " com.mlr.module.iot.service.video.runtime.VideoRuntimeService.preview(..)) ||"
                + " execution(*"
                + " com.mlr.module.iot.service.video.runtime.VideoRuntimeService.playback(..)) ||"
                + " execution(*"
                + " com.mlr.module.iot.service.video.runtime.VideoRuntimeService.catalog(..)) ||"
                + " execution(*"
                + " com.mlr.module.iot.service.video.runtime.VideoRuntimeService.ptz(..)) ||"
                + " execution(*"
                + " com.mlr.module.iot.service.video.runtime.VideoRuntimeService.recordQuery(..))")
    public Object start(ProceedingJoinPoint point) throws Throwable {
        if (!properties.isEnabled()) return point.proceed();
        return locked("resource-management:" + TenantContextHolder.getRequiredTenantId(), point, false);
    }

    @Around(
            "execution(*"
                + " com.mlr.module.iot.service.video.device.VideoDeviceServiceImpl.deleteDevice(..))"
                + " || execution(*"
                + " com.mlr.module.iot.service.video.channel.VideoChannelServiceImpl.deleteChannel(..))")
    public Object changeTenantResource(ProceedingJoinPoint point) throws Throwable {
        if (!properties.isEnabled()) return point.proceed();
        return locked(
                "resource-management:" + TenantContextHolder.getRequiredTenantId(), point, true);
    }

    @Around(
            "execution(*"
                + " com.mlr.module.iot.service.video.mediaserver.VideoMediaServerServiceImpl.deleteMediaServer(..))"
                + " || execution(*"
                + " com.mlr.module.iot.service.video.mediaserver.VideoMediaServerServiceImpl.updateMediaServer(..))")
    public Object changePlatformResource(ProceedingJoinPoint point) throws Throwable {
        if (!properties.isEnabled()) return point.proceed();
        return locked(PLATFORM_LOCK_KEY, point, true);
    }

    private Object locked(String lockKey, ProceedingJoinPoint point, boolean check) {
        return store.locked(
                lockKey,
                () -> {
                    if (check) checkNoActiveOperation(point);
                    try {
                        return point.proceed();
                    } catch (RuntimeException | Error ex) {
                        throw ex;
                    } catch (Throwable ex) {
                        throw new IllegalStateException(ErrorCodeConstants.VIDEO_RUNTIME_RESOURCE_GUARD_LOCKED_MESSAGE, ex);
                    }
                });
    }

    /** 存在未终结或未完成清理的会话时拒绝变更，避免留下无人回收的媒体资源。 */
    private void checkNoActiveOperation(ProceedingJoinPoint point) {
        Object arg = point.getArgs()[0];
        String method = point.getSignature().getName();
        boolean mediaServer = method.contains("MediaServer");
        Long id =
                arg instanceof Long value
                        ? value
                        : ((VideoMediaServerSaveReqVO) arg).getId();
        Long tenantId = mediaServer ? null : TenantContextHolder.getRequiredTenantId();
        for (VideoOperation operation : store.operations()) {
            if (operation.terminal() && !operation.isCleanupRequired()) continue;
            if (tenantId != null && !Objects.equals(operation.getTenantId(), tenantId)) continue;
            boolean matches =
                    mediaServer
                            ? Objects.equals(operation.getMediaServerId(), id)
                            : method.contains("Channel")
                                    ? Objects.equals(operation.getChannelId(), id)
                                    : Objects.equals(operation.getDeviceId(), id);
            if (matches)
                throw exception(
                        mediaServer
                                ? MEDIA_SERVER_IN_USE
                                : method.contains("Channel") ? CHANNEL_IN_USE : DEVICE_IN_USE);
        }
    }
}
