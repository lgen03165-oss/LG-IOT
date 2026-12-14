package com.mlr.module.iot.api.video;

import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.tenant.core.aop.TenantIgnore;
import com.mlr.module.iot.core.video.*;
import com.mlr.module.iot.service.video.runtime.*;

import jakarta.annotation.security.PermitAll;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

/** 独立网关认证入口；PermitAll仅跳过用户登录，业务层仍强制校验短效网关令牌。 */
@RestController
@RequiredArgsConstructor
@TenantIgnore
@RequestMapping("/rpc-api/iot/video")
public class VideoGatewayApi {
    private final VideoGatewayRuntimeService service;
    private final com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService platformRuntime;

    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/authenticate")
    public CommonResult<VideoDeviceCredentials> authenticate(
            @RequestHeader("Authorization") String authorization,
            @RequestBody VideoSipAuthenticate request) {
        return success(service.authenticate(authorization, request));
    }

    /** 网关重启后恢复注册登记；请求体为网关标识，令牌必须与之匹配。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/registrations")
    public CommonResult<java.util.List<VideoDeviceCredentials>> registrations(
            @RequestHeader("Authorization") String authorization, @RequestBody String gatewayId) {
        return success(service.registrations(authorization, gatewayId));
    }

    /** 级联注册摘要计算：密码留在服务端，网关只拿计算结果。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/platform-digest")
    public CommonResult<com.mlr.module.iot.core.video.VideoPlatformDigest> platformDigest(
            @RequestHeader("Authorization") String authorization,
            @RequestBody com.mlr.module.iot.core.video.VideoPlatformDigest request) {
        service.authorize(authorization, request.getGatewayId());
        return success(platformRuntime.digest(authorization, request));
    }

    /** 级联事件上报：上级注册结果、保活结果与上级发来的请求。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/platform-event")
    public CommonResult<Boolean> platformEvent(
            @RequestHeader("Authorization") String authorization,
            @RequestBody com.mlr.module.iot.core.video.VideoPlatformEvent event) {
        service.authorize(authorization, event.getGatewayId());
        platformRuntime.event(event);
        return success(true);
    }

    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/event")
    public CommonResult<Boolean> event(
            @RequestHeader("Authorization") String authorization,
            @RequestBody VideoGatewayEvent event) {
        service.event(authorization, event);
        return success(true);
    }
}
