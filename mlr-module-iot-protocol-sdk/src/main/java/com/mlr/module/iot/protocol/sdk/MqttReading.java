package com.mlr.module.iot.protocol.sdk;

import java.util.Map;

/** MQTT 驱动输出。响应码为空表示设备主动发起的消息，回执保留厂商结果码。 */
public final class MqttReading {
    private final String requestId;
    private final String method;
    private final Integer code;
    private final Map<String, Integer> properties;

    /** 使用不可变副本，避免后续投递受到插件修改。 */
    public MqttReading(String requestId, String method, Integer code, Map<String, Integer> properties) {
        this.requestId = requestId;
        this.method = method;
        this.code = code;
        this.properties = Map.copyOf(properties);
    }

    /** 厂商原始请求编号。 */
    public String getRequestId() {
        return requestId;
    }

    /** 平台物模型方法。 */
    public String getMethod() {
        return method;
    }

    /** 厂商应答结果。 */
    public Integer getCode() {
        return code;
    }

    /** 仅含协议已确认的属性。 */
    public Map<String, Integer> getProperties() {
        return properties;
    }
}
