package com.mlr.module.iot.gateway.service.device.remote;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import cn.hutool.core.lang.Assert;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.*;
import com.mlr.module.iot.core.topic.auth.IotDeviceRegisterReqDTO;
import com.mlr.module.iot.core.topic.auth.IotDeviceRegisterRespDTO;
import com.mlr.module.iot.core.topic.auth.IotSubDeviceRegisterRespDTO;
import com.mlr.module.iot.gateway.config.IotGatewayProperties;
import com.mlr.module.iot.gateway.config.IotRpcSignatureInterceptor;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static com.mlr.framework.common.exception.enums.GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR;

/**
 * Iot 设备信息 Service 实现类：调用远程的 device http 接口，进行设备认证、设备获取等
 *
 * @author 芋道源码
 */
@Service
@Slf4j
public class IotDeviceApiImpl implements IotDeviceCommonApi {

    @Resource
    private IotGatewayProperties gatewayProperties;
    @Resource
    private IotRpcSignatureInterceptor rpcSignatureInterceptor;

    private RestTemplate restTemplate;

    @PostConstruct
    public void init() {
        IotGatewayProperties.RpcProperties rpc = gatewayProperties.getRpc();
        restTemplate = new RestTemplateBuilder()
                .rootUri(rpc.getUrl())
                .readTimeout(rpc.getReadTimeout())
                .connectTimeout(rpc.getConnectTimeout())
                .additionalInterceptors(rpcSignatureInterceptor)
                .build();
    }

    @Override
    public CommonResult<Boolean> authDevice(IotDeviceAuthReqDTO authReqDTO) {
        return doPost("/rpc-api/iot/device/auth", authReqDTO, new ParameterizedTypeReference<>() { });
    }

    @Override
    public CommonResult<IotDeviceRespDTO> getDevice(IotDeviceGetReqDTO getReqDTO) {
        return doPost("/rpc-api/iot/device/get", getReqDTO, new ParameterizedTypeReference<>() { });
    }

    @Override
    public CommonResult<IotDeviceRespDTO> getCameraDevice(IotCameraDeviceGetReqDTO reqDTO) {
        return doPost("/rpc-api/iot/device/camera-get", reqDTO, new ParameterizedTypeReference<>() { });
    }

    @Override
    public CommonResult<IotCameraImageUploadRespDTO> uploadCameraImages(IotCameraImageUploadReqDTO reqDTO) {
        return doPost("/rpc-api/iot/device/camera-images", reqDTO, new ParameterizedTypeReference<>() { });
    }

    @Override
    public CommonResult<List<IotModbusDeviceConfigRespDTO>> getModbusDeviceConfigList(IotModbusDeviceConfigListReqDTO listReqDTO) {
        return doPost("/rpc-api/iot/modbus/config-list", listReqDTO, new ParameterizedTypeReference<>() { });
    }

    @Override
    public CommonResult<IotDeviceRegisterRespDTO> registerDevice(IotDeviceRegisterReqDTO reqDTO) {
        return doPost("/rpc-api/iot/device/register", reqDTO, new ParameterizedTypeReference<>() { });
    }

    @Override
    public CommonResult<List<IotSubDeviceRegisterRespDTO>> registerSubDevices(IotSubDeviceRegisterFullReqDTO reqDTO) {
        return doPost("/rpc-api/iot/device/register-sub", reqDTO, new ParameterizedTypeReference<>() { });
    }

    private <T, R> CommonResult<R> doPost(String url, T body,
                                          ParameterizedTypeReference<CommonResult<R>> responseType) {
        try {
            // 请求
            HttpEntity<T> requestEntity = new HttpEntity<>(body);
            ResponseEntity<CommonResult<R>> response = restTemplate.exchange(
                    url, HttpMethod.POST, requestEntity, responseType);
            // 响应
            CommonResult<R> result = response.getBody();
            Assert.notNull(result, ErrorCodeConstants.IOT_DEVICE_API_IMPL_DO_POST_MESSAGE);
            return result;
        } catch (Exception e) {
            log.error("[doPost][url({}) body({}) 发生异常]", url, body, e);
            return CommonResult.error(INTERNAL_SERVER_ERROR);
        }
    }

}
