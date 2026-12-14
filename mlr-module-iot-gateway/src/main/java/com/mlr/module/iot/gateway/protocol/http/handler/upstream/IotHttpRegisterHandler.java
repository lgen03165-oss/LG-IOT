package com.mlr.module.iot.gateway.protocol.http.handler.upstream;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import cn.hutool.core.lang.Assert;
import cn.hutool.extra.spring.SpringUtil;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.topic.auth.IotDeviceRegisterReqDTO;
import com.mlr.module.iot.core.topic.auth.IotDeviceRegisterRespDTO;
import io.vertx.ext.web.RoutingContext;

import static com.mlr.framework.common.pojo.CommonResult.success;

/**
 * IoT 网关 HTTP 协议的【设备动态注册】处理器
 * <p>
 * 用于直连设备/网关的一型一密动态注册，不需要认证
 *
 * @author 芋道源码
 * @see <a href="https://help.aliyun.com/zh/iot/user-guide/unique-certificate-per-product-verification">阿里云 - 一型一密</a>
 */
public class IotHttpRegisterHandler extends IotHttpAbstractHandler {

    public static final String PATH = "/auth/register/device";

    private final IotDeviceCommonApi deviceApi;

    public IotHttpRegisterHandler() {
        this.deviceApi = SpringUtil.getBean(IotDeviceCommonApi.class);
    }

    @Override
    public CommonResult<Object> handle0(RoutingContext context) {
        // 1. 解析参数
        IotDeviceRegisterReqDTO request = deserializeRequest(context, IotDeviceRegisterReqDTO.class);
        Assert.notNull(request, ErrorCodeConstants.IOT_COAP_REGISTER_SUB_HANDLER_HANDLE0_MESSAGE);
        Assert.notBlank(request.getProductKey(), ErrorCodeConstants.IOT_COAP_REGISTER_HANDLER_HANDLE0_MESSAGE);
        Assert.notBlank(request.getDeviceName(), ErrorCodeConstants.IOT_COAP_REGISTER_HANDLER_HANDLE0_MESSAGE_2);
        Assert.notBlank(request.getSign(), ErrorCodeConstants.IOT_COAP_REGISTER_HANDLER_HANDLE0_MESSAGE_3);

        // 2. 调用动态注册
        CommonResult<IotDeviceRegisterRespDTO> result = deviceApi.registerDevice(request);
        result.checkError();

        // 3. 返回结果
        return success(result.getData());
    }

}
