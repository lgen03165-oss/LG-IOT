package com.mlr.module.iot.gateway.protocol.mqtt.handler.downstream;

import com.mlr.module.iot.gateway.protocol.mqtt.IotYinerdaMqttAdapter;
import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import cn.hutool.core.lang.Assert;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.core.util.IotDeviceMessageUtils;
import com.mlr.module.iot.gateway.protocol.mqtt.manager.IotMqttConnectionManager;
import com.mlr.module.iot.gateway.service.device.message.IotDeviceMessageService;
import com.mlr.module.iot.gateway.util.IotMqttTopicUtils;
import io.netty.handler.codec.mqtt.MqttQoS;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * IoT 网关 MQTT 协议：下行消息处理器
 *
 * @author 芋道源码
 */
@Slf4j
@RequiredArgsConstructor
public class IotMqttDownstreamHandler {

    private final IotDeviceMessageService deviceMessageService;

    private final IotMqttConnectionManager connectionManager;
    private final IotYinerdaMqttAdapter relay;

    /**
     * 处理下行消息
     *
     * @param message 设备消息
     */
    public void handle(IotDeviceMessage message) {
        try {
            log.info("[handle][处理下行消息，设备 ID: {}，方法: {}，消息 ID: {}]",
                    message.getDeviceId(), message.getMethod(), message.getId());

            // 1. 检查设备连接
            IotMqttConnectionManager.ConnectionInfo connectionInfo = connectionManager.getConnectionInfoByDeviceId(
                    message.getDeviceId());
            if (connectionInfo == null) {
                log.warn("[handle][连接信息不存在，设备 ID: {}，方法: {}，消息 ID: {}]",
                        message.getDeviceId(), message.getMethod(), message.getId());
                return;
            }

            // 厂商连接只使用专用主题，失败不回退到通用主题。
            if (connectionInfo.getYinerdaPrefix() != null) {
                relay.send(connectionInfo, message);
                return;
            }
            // 2.1 序列化消息
            byte[] payload = deviceMessageService.serializeDeviceMessage(message, connectionInfo.getProductKey(),
                    connectionInfo.getDeviceName());
            Assert.isTrue(payload != null && payload.length > 0, ErrorCodeConstants.IOT_MQTT_DOWNSTREAM_HANDLER_HANDLE_MESSAGE);
            // 2.2 构建主题
            Assert.notBlank(message.getMethod(), ErrorCodeConstants.IOT_MQTT_DOWNSTREAM_HANDLER_HANDLE_MESSAGE_2);
            boolean isReply = IotDeviceMessageUtils.isReplyMessage(message);
            String topic = IotMqttTopicUtils.buildTopicByMethod(message.getMethod(), connectionInfo.getProductKey(),
                    connectionInfo.getDeviceName(), isReply);
            Assert.notBlank(topic, ErrorCodeConstants.IOT_MQTT_DOWNSTREAM_HANDLER_HANDLE_MESSAGE_3);

            // 3. 发送到设备
            boolean success = connectionManager.sendToDevice(message.getDeviceId(), topic, payload,
                    MqttQoS.AT_LEAST_ONCE.value(), false);
            if (!success) {
                throw new RuntimeException(ErrorCodeConstants.IOT_MQTT_DOWNSTREAM_HANDLER_HANDLE_MESSAGE_4);
            }
            log.info("[handle][下行消息发送成功，设备 ID: {}，方法: {}，消息 ID: {}，主题: {}，数据长度: {} 字节]",
                    message.getDeviceId(), message.getMethod(), message.getId(), topic, payload.length);
        } catch (Exception e) {
            log.error("[handle][处理下行消息失败，设备 ID: {}，方法: {}，消息内容: {}]",
                    message.getDeviceId(), message.getMethod(), message, e);
        }
    }

}
