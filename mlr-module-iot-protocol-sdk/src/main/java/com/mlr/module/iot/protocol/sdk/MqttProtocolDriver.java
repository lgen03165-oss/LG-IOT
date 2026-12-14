package com.mlr.module.iot.protocol.sdk;

import java.util.Map;

/** JSON MQTT 驱动。宿主负责连接、JSON 转换和消息投递，驱动不持有网络资源。 */
public interface MqttProtocolDriver extends ProtocolDriver {

    /** 生成从设备上行的精确主题，禁止订阅通配符。 */
    String upstream(String prefix, String device);

    /** 生成设备订阅的下行主题。 */
    String downstream(String prefix, String device);

    /** 使用已认证连接的设备标识校验报文，返回属性或带原始请求编号的回执。 */
    MqttReading receive(String device, Map<String, Object> body);

    /** 将平台的读写请求转换成厂商报文。 */
    Map<String, Object> command(String requestId, String method, Object params);

    @Override
    default boolean isPush() {
        return true;
    }

    /** MQTT 报文必须绑定设备身份，通过 receive 接口解析。 */
    @Override
    default ProtocolDecodeResult decode(byte[] payload) {
        throw new UnsupportedOperationException("MQTT 报文需使用已认证的设备标识");
    }
}
