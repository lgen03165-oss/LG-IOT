package com.mlr.module.iot.api.access;

import com.mlr.framework.common.enums.RpcConstants;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.web.core.util.WebFrameworkUtils;
import com.mlr.module.iot.core.biz.IotAccessRuntimeApi;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSnapshotDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeStatusDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSyncDTO;
import com.mlr.module.iot.core.security.InternalHeaderConstants;
import com.mlr.module.iot.service.access.IotAccessRuntimeService;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.mlr.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.framework.common.pojo.CommonResult.success;

/** 协议网关的内部接入配置 API，复用现有服务签名校验。 */
@RestController
@RequestMapping(RpcConstants.RPC_API_PREFIX + "/iot/access-runtime")
public class IotAccessRuntimeApiImpl implements IotAccessRuntimeApi {

    @Resource
    private IotAccessRuntimeService service;

    @Override
    @PostMapping("/synchronize")
    @PermitAll
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false, responseEnable = false)
    public CommonResult<IotAccessRuntimeSnapshotDTO> synchronize(@RequestBody IotAccessRuntimeSyncDTO request) {
        requireGatewaySignature();
        return success(service.synchronize(request));
    }

    @Override
    @PostMapping("/release-lease")
    @PermitAll
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false)
    public CommonResult<Boolean> releaseLease(@RequestBody IotAccessRuntimeSyncDTO request) {
        requireGatewaySignature();
        return success(service.releaseLease(request));
    }

    @Override
    @PostMapping("/report")
    @PermitAll
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false)
    public CommonResult<Boolean> report(@RequestBody IotAccessRuntimeStatusDTO status) {
        requireGatewaySignature();
        return success(service.report(status));
    }

    private static void requireGatewaySignature() {
        HttpServletRequest request = WebFrameworkUtils.getRequest();
        if (request == null || !Boolean.TRUE.equals(
                request.getAttribute(InternalHeaderConstants.RPC_SERVICE_VERIFIED_ATTRIBUTE))
                || !"iot-gateway".equals(request.getHeader(InternalHeaderConstants.RPC_SERVICE_ID_HEADER))) {
            throw exception(FORBIDDEN);
        }
    }

    @Override
    @PostMapping("/renew-lease")
    @PermitAll
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false)
    public CommonResult<Boolean> renewLease(@RequestBody IotAccessRuntimeSyncDTO request) {
        requireGatewaySignature();
        return success(service.renewLease(request));
    }
}
