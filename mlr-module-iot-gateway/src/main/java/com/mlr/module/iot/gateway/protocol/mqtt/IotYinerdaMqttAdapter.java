package com.mlr.module.iot.gateway.protocol.mqtt;

import com.mlr.module.iot.gateway.protocol.mqtt.manager.IotMqttConnectionManager.PendingCommand;
import com.mlr.module.iot.protocol.sdk.MqttProtocolDriver;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.IotDeviceGetReqDTO;
import com.mlr.module.iot.core.biz.dto.IotDeviceRespDTO;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.core.util.IotDeviceAuthUtils;
import com.mlr.module.iot.gateway.protocol.mqtt.manager.IotMqttConnectionManager;
import com.mlr.module.iot.gateway.protocol.mqtt.manager.IotMqttConnectionManager.ConnectionInfo;
import io.vertx.mqtt.MqttEndpoint;
import lombok.RequiredArgsConstructor;

import java.util.Objects;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.gateway.enums.ErrorCodeConstants.*;

/** 银尔达专用准入和 ACL；每次消息重新核权威归属，复用现有设备消息生产链。 */
@RequiredArgsConstructor
public final class IotYinerdaMqttAdapter {
    private final IotMqttConfig.YinerdaConfig config;
    private final IotDeviceCommonApi devices;
    private final IotDeviceMessageProducer producer;
    private final IotMqttConnectionManager connections;
    private final String serverId;
    private final MqttProtocolDriver driver;

    /** 只有明确配置的连接才进入厂商认证。 */
    public boolean registered(String id) {
        return config != null && config.isEnabled() && id != null && config.getDeviceNames() != null
                && config.getDeviceNames().contains(id);
    }

    /** 银尔达产品不得凭通用用户名或动态注册绕过厂家协议。 */
    public boolean isReservedUsername(String username) {
        if (username == null || config == null || config.getProductKey() == null || config.getProductKey().isBlank()) {
            return false;
        }
        var identity = IotDeviceAuthUtils.parseUsername(username);
        return identity != null && config.getProductKey().equals(identity.getProductKey());
    }

    /** 同时校验厂商入口开关、白名单和权威设备归属。 */
    public boolean authenticate(MqttEndpoint endpoint) {
        try {
            String imei = endpoint.clientIdentifier();
            if (endpoint.auth() != null && (!empty(endpoint.auth().getUsername()) || !empty(endpoint.auth().getPassword()))) {
                return false;
            }
            IotDeviceRespDTO device = requireDevice(imei);
            ConnectionInfo connection = new ConnectionInfo().setDeviceId(device.getId())
                    .setProductKey(device.getProductKey()).setDeviceName(imei).setTenantId(device.getTenantId())
                    .setYinerdaPrefix(config.getTopicPrefix()).setRemoteAddress(connections.getEndpointAddress(endpoint));
            connections.registerConnection(endpoint, connection);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean empty(String value) {
        return value == null || value.isEmpty();
    }

    private IotDeviceRespDTO requireDevice(String imei) {
        if (config == null || !config.isEnabled() || !config.isAnonymousEnabled()
                || config.getProductKey() == null || config.getProductKey().isBlank()
                || config.getTenantId() == null || config.getTenantId() <= 0
                || config.getTopicPrefix() == null || !config.getTopicPrefix().matches("[A-Za-z0-9_-]{1,64}")
                || imei == null || !imei.matches("[0-9]{15}")
                || config.getDeviceNames() == null || !config.getDeviceNames().contains(imei)) {
            throw exception(YINERDA_ACCESS_DENIED);
        }
        var result = devices.getDevice(new IotDeviceGetReqDTO().setFresh(true).setTenantId(config.getTenantId())
                .setProductKey(config.getProductKey()).setDeviceName(imei));
        IotDeviceRespDTO device = result == null || !result.isSuccess() ? null : result.getCheckedData();
        if (device == null || device.getId() == null || !Boolean.TRUE.equals(device.getAuthoritative())
                || !Objects.equals(config.getTenantId(), device.getTenantId())
                || !Objects.equals(config.getProductKey(), device.getProductKey()) || !imei.equals(device.getDeviceName())
                || !"mqtt".equalsIgnoreCase(device.getProtocolType())) {
            throw exception(YINERDA_ACCESS_DENIED);
        }
        return device;
    }

    /** 重新核验当前设备及连接代次。 */
    public void requireCurrent(ConnectionInfo connection) {
        IotDeviceRespDTO device = requireDevice(connection.getDeviceName());
        if (connections.getConnectionInfoByDeviceId(device.getId()) != connection
                || !Objects.equals(device.getId(), connection.getDeviceId())
                || !Objects.equals(device.getProductKey(), connection.getProductKey())
                || !Objects.equals(device.getTenantId(), connection.getTenantId())
                || !Objects.equals(config.getTopicPrefix(), connection.getYinerdaPrefix())) {
            throw exception(YINERDA_ACCESS_DENIED);
        }
    }

    /** 仅允许精确订阅本机下行主题。 */
    public boolean canSubscribe(ConnectionInfo connection, String topic) {
        try {
            requireCurrent(connection);
            return downTopic(connection).equals(topic);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 只接收当前连接的上报和未超时的关联回执。 */
    public void receive(MqttEndpoint endpoint, String topic, String payload) {
        ConnectionInfo connection = connections.getConnectionInfo(endpoint);
        if (connection == null || !upTopic(connection).equals(topic)) {
            throw exception(YINERDA_TOPIC_DENIED);
        }
        requireCurrent(connection);
        IotDeviceMessage message = YinerdaPayload.decode(driver, connection.getDeviceName(), payload);
        if (message.getCode() != null) {
            var pending = connection.getPendingCommands();
            PendingCommand expected = pending.get(message.getRequestId());
            if (expected == null || expected.expired() || !expected.getMethod().equals(message.getMethod())
                    || !pending.remove(message.getRequestId(), expected)) {
                return;
            }
        }
        publish(connection, message);
    }

    /** 按已认证的设备身份投递消息。 */
    public void publish(ConnectionInfo connection, IotDeviceMessage message) {
        producer.sendDeviceMessage(message.setDeviceId(connection.getDeviceId()).setTenantId(connection.getTenantId())
                .setServerId(serverId));
    }

    /** 只对已订阅的设备发送一次请求，写操作默认关闭。 */
    public void send(ConnectionInfo connection, IotDeviceMessage message) {
        requireCurrent(connection);
        if (!Objects.equals(connection.getTenantId(), message.getTenantId())
                || !Objects.equals(connection.getDeviceId(), message.getDeviceId())) {
            throw exception(YINERDA_TOPIC_DENIED);
        }
        byte[] payload = YinerdaPayload.encode(driver, message);
        if (payload == null) {
            return;
        }
        if ("thing.property.set".equals(message.getMethod()) && !config.isControlEnabled()) {
            throw exception(YINERDA_COMMAND_DENIED);
        }
        var pending = connection.getPendingCommands();
        String id = message.getRequestId();
        PendingCommand command = new PendingCommand(message.getMethod(),
                System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30));
        // 校验与发送共用连接替换锁，不能把旧代请求发送至刚重连的设备。
        synchronized (connections) {
            pending.entrySet().removeIf(entry -> entry.getValue().expired());
            if (connections.getConnectionInfoByDeviceId(message.getDeviceId()) != connection
                    || !connection.isCommandSubscribed() || pending.size() >= 128
                    || pending.putIfAbsent(id, command) != null) {
                throw exception(YINERDA_COMMAND_DENIED);
            }
            if (!connections.sendToDevice(connection.getDeviceId(), downTopic(connection), payload, 1, false)) {
                pending.remove(id, command);
                throw exception(YINERDA_SEND_FAILED);
            }
        }
    }

    /** 按设备生成上行主题。 */
    public String upTopic(ConnectionInfo connection) {
        return driver.upstream(connection.getYinerdaPrefix(), connection.getDeviceName());
    }

    /** 按设备生成下行主题。 */
    public String downTopic(ConnectionInfo connection) {
        return driver.downstream(connection.getYinerdaPrefix(), connection.getDeviceName());
    }
}
