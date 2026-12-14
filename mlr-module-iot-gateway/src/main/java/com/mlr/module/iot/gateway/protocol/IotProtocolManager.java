package com.mlr.module.iot.gateway.protocol;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import cn.hutool.core.util.BooleanUtil;
import com.mlr.module.iot.core.enums.IotProtocolTypeEnum;
import com.mlr.module.iot.gateway.config.IotGatewayProperties;
import com.mlr.module.iot.gateway.protocol.access.IotPublishedAccessRuntime;
import com.mlr.module.iot.gateway.protocol.coap.IotCoapProtocol;
import com.mlr.module.iot.gateway.protocol.emqx.IotEmqxProtocol;
import com.mlr.module.iot.gateway.protocol.http.IotHttpProtocol;
import com.mlr.module.iot.gateway.protocol.modbus.tcpclient.IotModbusTcpClientProtocol;
import com.mlr.module.iot.gateway.protocol.modbus.tcpserver.IotModbusTcpServerProtocol;
import com.mlr.module.iot.gateway.protocol.mqtt.IotMqttProtocol;
import com.mlr.module.iot.gateway.protocol.tcp.IotTcpProtocol;
import com.mlr.module.iot.gateway.protocol.udp.IotUdpProtocol;
import com.mlr.module.iot.gateway.protocol.websocket.IotWebSocketProtocol;
import com.mlr.module.iot.gateway.protocol.w610.W610TcpProtocol;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import cn.hutool.extra.spring.SpringUtil;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;

import java.util.ArrayList;
import java.util.List;

/**
 * IoT 协议管理器：负责根据配置创建和管理协议实例
 *
 * @author 芋道源码
 */
@Slf4j
public class IotProtocolManager implements SmartLifecycle {

    private final IotGatewayProperties gatewayProperties;
    private final IotPublishedAccessRuntime publishedRuntime;

    /**
     * 协议实例列表
     */
    private final List<IotProtocol> protocols = new ArrayList<>();

    @Getter
    private volatile boolean running = false;

    /** 装配常规协议与发布快照的统一启动顺序。 */
    public IotProtocolManager(IotGatewayProperties gatewayProperties, IotPublishedAccessRuntime publishedRuntime) {
        this.gatewayProperties = gatewayProperties;
        this.publishedRuntime = publishedRuntime;
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        try {
            startProtocols();
        } catch (RuntimeException | LinkageError failure) {
            stopProtocols();
            throw failure;
        }
        running = true;
        log.info("[start][协议管理器启动完成，共启动 {} 个 YAML 协议实例]", protocols.size());
    }

    private void startProtocols() {
        List<IotGatewayProperties.ProtocolProperties> protocolConfigs = gatewayProperties.getProtocols();
        List<W610TcpProtocol> legacyListeners = new ArrayList<>();
        if (protocolConfigs != null) {
            for (IotGatewayProperties.ProtocolProperties config : protocolConfigs) {
                if (BooleanUtil.isFalse(config.getEnabled())) {
                    log.info("[start][协议实例 {} 未启用，跳过]", config.getId());
                    continue;
                }
                IotProtocol protocol = createProtocol(config);
                if (protocol == null) {
                    continue;
                }
                protocols.add(protocol);
                if (protocol instanceof W610TcpProtocol w610) {
                    legacyListeners.add(w610);
                } else {
                    protocol.start();
                }
            }
        }
        publishedRuntime.start(legacyListeners);
    }

    @Override
    public void stop() {
        if (!running) {
            return;
        }
        stopProtocols();
        running = false;
        log.info("[stop][协议管理器已停止]");
    }

    private void stopProtocols() {
        publishedRuntime.stop();
        for (IotProtocol protocol : protocols) {
            try {
                protocol.stop();
            } catch (Exception e) {
                log.error("[stop][协议实例 {} 停止失败]", protocol.getId(), e);
            }
        }
        protocols.clear();
    }

    /**
     * 创建协议实例
     *
     * @param config 协议实例配置
     * @return 协议实例
     */
    @SuppressWarnings({"EnhancedSwitchMigration"})
    private IotProtocol createProtocol(IotGatewayProperties.ProtocolProperties config) {
        IotProtocolTypeEnum protocolType = IotProtocolTypeEnum.of(config.getProtocol());
        if (protocolType == null) {
            log.error("[createProtocol][协议实例 {} 的协议类型 {} 不存在]", config.getId(), config.getProtocol());
            return null;
        }
        switch (protocolType) {
            case HTTP:
                return createHttpProtocol(config);
            case TCP:
                return createTcpProtocol(config);
            case UDP:
                return createUdpProtocol(config);
            case COAP:
                return createCoapProtocol(config);
            case WEBSOCKET:
                return createWebSocketProtocol(config);
            case MQTT:
                return createMqttProtocol(config);
            case EMQX:
                return createEmqxProtocol(config);
            case MODBUS_TCP_CLIENT:
                return createModbusTcpClientProtocol(config);
            case MODBUS_TCP_SERVER:
                return createModbusTcpServerProtocol(config);
            default:
                throw new IllegalArgumentException(String.format(
                        ErrorCodeConstants.IOT_PROTOCOL_MANAGER_CREATE_PROTOCOL_MESSAGE, config.getId(), protocolType));
        }
    }

    /**
     * 创建 HTTP 协议实例
     *
     * @param config 协议实例配置
     * @return HTTP 协议实例
     */
    private IotHttpProtocol createHttpProtocol(IotGatewayProperties.ProtocolProperties config) {
        return new IotHttpProtocol(config);
    }

    /**
     * 创建 TCP 协议实例
     *
     * @param config 协议实例配置
     * @return TCP 协议实例
     */
    private IotProtocol createTcpProtocol(IotGatewayProperties.ProtocolProperties config) {
        if (config.getW610() != null) {
            return new W610TcpProtocol(config, SpringUtil.getBean(IotDeviceCommonApi.class),
                    SpringUtil.getBean(IotDeviceMessageProducer.class));
        }
        return new IotTcpProtocol(config);
    }

    /**
     * 创建 UDP 协议实例
     *
     * @param config 协议实例配置
     * @return UDP 协议实例
     */
    private IotUdpProtocol createUdpProtocol(IotGatewayProperties.ProtocolProperties config) {
        return new IotUdpProtocol(config);
    }

    /**
     * 创建 CoAP 协议实例
     *
     * @param config 协议实例配置
     * @return CoAP 协议实例
     */
    private IotCoapProtocol createCoapProtocol(IotGatewayProperties.ProtocolProperties config) {
        return new IotCoapProtocol(config);
    }

    /**
     * 创建 WebSocket 协议实例
     *
     * @param config 协议实例配置
     * @return WebSocket 协议实例
     */
    private IotWebSocketProtocol createWebSocketProtocol(IotGatewayProperties.ProtocolProperties config) {
        return new IotWebSocketProtocol(config);
    }

    /**
     * 创建 MQTT 协议实例
     *
     * @param config 协议实例配置
     * @return MQTT 协议实例
     */
    private IotMqttProtocol createMqttProtocol(IotGatewayProperties.ProtocolProperties config) {
        return new IotMqttProtocol(config);
    }

    /**
     * 创建 EMQX 协议实例
     *
     * @param config 协议实例配置
     * @return EMQX 协议实例
     */
    private IotEmqxProtocol createEmqxProtocol(IotGatewayProperties.ProtocolProperties config) {
        return new IotEmqxProtocol(config);
    }

    /**
     * 创建 Modbus TCP Client 协议实例
     *
     * @param config 协议实例配置
     * @return Modbus TCP Client 协议实例
     */
    private IotModbusTcpClientProtocol createModbusTcpClientProtocol(IotGatewayProperties.ProtocolProperties config) {
        return new IotModbusTcpClientProtocol(config);
    }

    /**
     * 创建 Modbus TCP Server 协议实例
     *
     * @param config 协议实例配置
     * @return Modbus TCP Server 协议实例
     */
    private IotModbusTcpServerProtocol createModbusTcpServerProtocol(IotGatewayProperties.ProtocolProperties config) {
        return new IotModbusTcpServerProtocol(config);
    }

}
