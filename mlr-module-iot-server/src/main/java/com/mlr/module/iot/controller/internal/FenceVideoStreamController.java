package com.mlr.module.iot.controller.internal;

import com.mlr.framework.apilog.core.annotation.ApiAccessLog;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.aop.TenantIgnore;
import com.mlr.module.iot.service.video.runtime.FenceVideoSourceService;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

/** IoT 内网围栏视频出口，租户及通道从签名凭据核验。 */
@RestController
@TenantIgnore
@Slf4j
public class FenceVideoStreamController {

    @Resource
    private FenceVideoSourceService sources;

    /** 为分析服务转发当前视频流，关闭连接即释放独立的 IoT 观看租约。 */
    @GetMapping("/internal/warehouse-fence-stream/{token}")
    @PermitAll
    @ApiAccessLog(enable = false)
    public void stream(@PathVariable String token, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        response.setContentType("video/mp4");
        try {
            sources.stream(token, response.getOutputStream());
        } catch (AccessDeniedException denied) {
            response.setStatus(HttpStatus.FORBIDDEN.value());
        } catch (ServiceException | ResponseStatusException | IOException unavailable) {
            // 视频断开或首帧不可用由分析端按流中断处理，避免把含凭据的路径交给通用异常日志。
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        } catch (RuntimeException failure) {
            log.warn("围栏视频转发失败，异常类型 {}", failure.getClass().getSimpleName());
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        }
    }
}
