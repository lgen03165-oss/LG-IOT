package com.mlr.module.iot.gateway.protocol.w610;

import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.gateway.config.IotGatewayProperties.ProtocolProperties;
import com.mlr.module.iot.gateway.protocol.access.TcpAccessProtocol;
import com.mlr.protocol.w610.W610Driver;

/** 旧 YAML 入口仍使用内置 W610 驱动，平台发布使用经过摘要校验的独立协议包。 */
public final class W610TcpProtocol extends TcpAccessProtocol {

    /** 保留原配置入口和连接生命周期。 */
    public W610TcpProtocol(ProtocolProperties properties, IotDeviceCommonApi devices, IotDeviceMessageProducer producer) {
        super(properties, properties.getW610(), devices, producer, ignored -> new W610Driver());
    }

    /** 首次接管须沿用原设备协议，避免只校验站号而切换到其他驱动。 */
    public String legacyDriverKey() {
        return W610Driver.DRIVER_KEY;
    }
}
