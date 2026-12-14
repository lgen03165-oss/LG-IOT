package com.mlr.module.iot.api.video;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.apilog.core.annotation.ApiAccessLog;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.security.InternalHeaderConstants;
import com.mlr.framework.web.core.util.WebFrameworkUtils;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

/** 内部发布核验只读取运行实例已绑定的视频开关，不读取数据库或返回凭据。 */
@RestController
public class VideoRuntimeConfigurationApi {
    private final VideoRuntimeProperties properties;

    public VideoRuntimeConfigurationApi(VideoRuntimeProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/rpc-api/iot/video/runtime-configuration")
    @PermitAll
    @ApiAccessLog(responseEnable = false)
    public CommonResult<Map<String, Boolean>> getConfiguration() {
        HttpServletRequest request = WebFrameworkUtils.getRequest();
        if (request == null || !Boolean.TRUE.equals(request.getAttribute(InternalHeaderConstants.RPC_SERVICE_VERIFIED_ATTRIBUTE))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, ErrorCodeConstants.VIDEO_RUNTIME_CONFIGURATION_API_GET_CONFIGURATION_MESSAGE);
        }
        if (!"iot-gateway".equals(request.getHeader(InternalHeaderConstants.RPC_SERVICE_ID_HEADER))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, ErrorCodeConstants.VIDEO_RUNTIME_CONFIGURATION_API_GET_CONFIGURATION_MESSAGE_2);
        }
        return CommonResult.success(Map.of(
                "enabled", properties.isEnabled(),
                "recordTasksEnabled", properties.isRecordTasksEnabled(),
                "recordPlanEnabled", properties.isRecordPlanEnabled()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<CommonResult<?>> accessError(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .body(CommonResult.error(ex.getStatusCode().value(), ex.getReason()));
    }
}
