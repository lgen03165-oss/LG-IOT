package com.mlr.module.iot.gateway.protocol.mqtt;

import tools.jackson.core.type.TypeReference;
import com.mlr.framework.common.util.json.JsonUtils;
import com.mlr.module.iot.protocol.sdk.MqttReading;
import com.mlr.module.iot.protocol.sdk.MqttProtocolDriver;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;

import java.util.Map;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.gateway.enums.ErrorCodeConstants.*;

/** 银尔达旧协议转换；只提取已核实属性，不补造测量值或厂家应答。 */
public final class YinerdaPayload {
    private YinerdaPayload() { }

    /** 保留厂商请求编号和原始结果，属性由驱动校验。 */
    public static IotDeviceMessage decode(MqttProtocolDriver driver, String device, String payload) {
        MqttReading reading;
        try {
            Map<String, Object> body = JsonUtils.getObjectMapper().readValue(payload, new TypeReference<Map<String, Object>>() { });
            reading = driver.receive(device, body);
        } catch (RuntimeException failure) {
            throw exception(YINERDA_PAYLOAD_INVALID);
        }
        if (reading.getCode() != null) {
            Object data = reading.getProperties().isEmpty() ? null : reading.getProperties();
            return IotDeviceMessage.replyOf(reading.getRequestId(), reading.getMethod(), data, reading.getCode(),
                    reading.getCode() == 0 ? YINERDA_EXECUTION_SUCCESS : YINERDA_EXECUTION_FAILED);
        }
        if ("thing.state.update".equals(reading.getMethod())) {
            return IotDeviceMessage.buildStateUpdateOnline().setRequestId(reading.getRequestId());
        }
        return IotDeviceMessage.requestOf(reading.getRequestId(), reading.getMethod(), reading.getProperties());
    }

    /** 忽略平台自动应答，厂商协议只编码物模型读写请求。 */
    public static byte[] encode(MqttProtocolDriver driver, IotDeviceMessage message) {
        if (message.getCode() != null || "thing.property.post".equals(message.getMethod())
                || "thing.auth.register".equals(message.getMethod()) || "thing.state.update".equals(message.getMethod())) {
            return null;
        }
        try {
            return JsonUtils.toJsonString(driver.command(message.getRequestId(), message.getMethod(), message.getParams()))
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException failure) {
            throw exception(YINERDA_COMMAND_DENIED);
        }
    }
}
