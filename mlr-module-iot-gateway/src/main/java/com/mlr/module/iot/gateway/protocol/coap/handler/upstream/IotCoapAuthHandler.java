package com.mlr.module.iot.gateway.protocol.coap.handler.upstream;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import cn.hutool.core.lang.Assert;
import cn.hutool.core.map.MapUtil;
import cn.hutool.core.util.BooleanUtil;
import cn.hutool.extra.spring.SpringUtil;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.IotDeviceAuthReqDTO;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.core.topic.IotDeviceIdentity;
import com.mlr.module.iot.gateway.service.auth.IotDeviceTokenService;
import com.mlr.module.iot.gateway.service.device.message.IotDeviceMessageService;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.californium.core.server.resources.CoapExchange;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.gateway.enums.ErrorCodeConstants.DEVICE_AUTH_FAIL;

/**
 * IoT 网关 CoAP 协议的【认证】处理器
 *
 * @author 芋道源码
 */
@Slf4j
public class IotCoapAuthHandler extends IotCoapAbstractHandler {

    private final String serverId;

    private final IotDeviceTokenService deviceTokenService;
    private final IotDeviceCommonApi deviceApi;
    private final IotDeviceMessageService deviceMessageService;

    public IotCoapAuthHandler(String serverId) {
        this.serverId = serverId;
        this.deviceTokenService = SpringUtil.getBean(IotDeviceTokenService.class);
        this.deviceApi = SpringUtil.getBean(IotDeviceCommonApi.class);
        this.deviceMessageService = SpringUtil.getBean(IotDeviceMessageService.class);
    }

    @Override
    @SuppressWarnings("DuplicatedCode")
    protected CommonResult<Object> handle0(CoapExchange exchange) {
        // 1. 解析参数
        IotDeviceAuthReqDTO request = deserializeRequest(exchange, IotDeviceAuthReqDTO.class);
        Assert.notNull(request, ErrorCodeConstants.IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE);
        Assert.notBlank(request.getClientId(), ErrorCodeConstants.IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE_2);
        Assert.notBlank(request.getUsername(), ErrorCodeConstants.IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE_3);
        Assert.notBlank(request.getPassword(), ErrorCodeConstants.IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE_4);

        // 2.1 执行认证
        CommonResult<Boolean> result = deviceApi.authDevice(request);
        result.checkError();
        if (BooleanUtil.isFalse(result.getData())) {
            throw exception(DEVICE_AUTH_FAIL);
        }
        // 2.2 生成 Token
        IotDeviceIdentity deviceInfo = deviceTokenService.parseUsername(request.getUsername());
        Assert.notNull(deviceInfo, ErrorCodeConstants.IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE_5);
        String token = deviceTokenService.createToken(deviceInfo.getProductKey(), deviceInfo.getDeviceName());
        Assert.notBlank(token, ErrorCodeConstants.IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE_6);

        // 3. 执行上线
        IotDeviceMessage message = IotDeviceMessage.buildStateUpdateOnline();
        deviceMessageService.sendDeviceMessage(message,
                deviceInfo.getProductKey(), deviceInfo.getDeviceName(), serverId);

        // 4. 构建响应数据
        return CommonResult.success(MapUtil.of("token", token));
    }

}
