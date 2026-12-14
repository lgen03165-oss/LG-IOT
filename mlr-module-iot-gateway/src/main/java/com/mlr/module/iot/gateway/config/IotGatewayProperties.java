package com.mlr.module.iot.gateway.config;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import com.mlr.module.iot.core.enums.IotProtocolTypeEnum;
import com.mlr.module.iot.gateway.protocol.coap.IotCoapConfig;
import com.mlr.module.iot.gateway.protocol.emqx.IotEmqxConfig;
import com.mlr.module.iot.gateway.protocol.http.IotHttpConfig;
import com.mlr.module.iot.gateway.protocol.modbus.tcpclient.IotModbusTcpClientConfig;
import com.mlr.module.iot.gateway.protocol.modbus.tcpserver.IotModbusTcpServerConfig;
import com.mlr.module.iot.gateway.protocol.mqtt.IotMqttConfig;
import com.mlr.module.iot.gateway.protocol.tcp.IotTcpConfig;
import com.mlr.module.iot.gateway.protocol.udp.IotUdpConfig;
import com.mlr.module.iot.gateway.protocol.websocket.IotWebSocketConfig;
import com.mlr.module.iot.gateway.protocol.w610.W610Config;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "mlr.iot.gateway")
@Validated
@Data
public class IotGatewayProperties {

    /**
     * 设备 RPC 服务配置
     */
    private RpcProperties rpc;
    /**
     * Token 配置
     */
    private TokenProperties token;

    /**
     * 协议实例列表
     */
    private List<ProtocolProperties> protocols;

    /** 平台发布形成的动态接入配置，仅在节点编码非空时启用。 */
    @Valid
    private AccessRuntimeProperties accessRuntime = new AccessRuntimeProperties();

    /** 本进程由部署环境指定的节点身份、制品目录与可用端口。 */
    @Data
    public static class AccessRuntimeProperties {
        private String nodeCode = "";
        private String artifactDirectory = "/opt/mlr/iot-protocols";
        private Duration refreshInterval = Duration.ofSeconds(10);

        /** 容器部署开启，只有生成过宿主机映射的端口才允许生效。 */
        private boolean enforceDeployedPorts;

        /** 容器发布流程为本节点声明并映射的 TCP 端口。 */
        private List<Integer> allowedTcpPorts = List.of();
    }

    @Data
    public static class RpcProperties {

        /**
         * 主程序 API 地址
         */
        @NotEmpty(message = ErrorCodeConstants.RPC_PROPERTIES_URL_MESSAGE)
        private String url;
        /**
         * 连接超时时间
         */
        @NotNull(message = ErrorCodeConstants.RPC_PROPERTIES_CONNECT_TIMEOUT_MESSAGE)
        private Duration connectTimeout;
        /**
         * 读取超时时间
         */
        @NotNull(message = ErrorCodeConstants.RPC_PROPERTIES_READ_TIMEOUT_MESSAGE)
        private Duration readTimeout;

    }

    @Data
    public static class TokenProperties {

        /**
         * 密钥
         */
        @NotEmpty(message = ErrorCodeConstants.TOKEN_PROPERTIES_SECRET_MESSAGE)
        private String secret;
        /**
         * 令牌有效期
         */
        @NotNull(message = ErrorCodeConstants.TOKEN_PROPERTIES_EXPIRATION_MESSAGE)
        private Duration expiration;

    }

    /**
     * 协议实例配置
     */
    @Data
    public static class ProtocolProperties {

        /**
         * 协议实例 ID，如 "http-alink"、"tcp-binary"
         */
        @NotEmpty(message = ErrorCodeConstants.PROTOCOL_PROPERTIES_ID_MESSAGE)
        private String id;
        /**
         * 是否启用
         */
        @NotNull(message = ErrorCodeConstants.PROTOCOL_PROPERTIES_ENABLED_MESSAGE)
        private Boolean enabled = true;
        /**
         * 协议类型
         *
         * @see com.mlr.module.iot.core.enums.IotProtocolTypeEnum
         */
        @NotEmpty(message = ErrorCodeConstants.PROTOCOL_PROPERTIES_PROTOCOL_MESSAGE)
        private String protocol;
        /**
         * 服务端口
         * <p>
         * 不同协议含义不同：
         * 1. TCP/UDP/HTTP/WebSocket/MQTT/CoAP：对应网关自身监听的服务端口
         * 2. EMQX：对应网关提供给 EMQX 回调的 HTTP Hook 端口（/mqtt/auth、/mqtt/acl、/mqtt/event）
         */
        @NotNull(message = ErrorCodeConstants.PROTOCOL_PROPERTIES_PORT_MESSAGE)
        private Integer port;
        /**
         * 序列化类型（可选）
         *
         * @see com.mlr.module.iot.core.enums.IotSerializeTypeEnum
         *
         * 为什么是可选的呢？
         * 1. {@link IotProtocolTypeEnum#HTTP}、{@link IotProtocolTypeEnum#COAP} 协议，目前强制是 JSON 格式
         * 2. {@link IotProtocolTypeEnum#EMQX} 协议，目前支持根据产品（设备）配置的序列化类型来解析
         */
        private String serialize;

        // ========== SSL 配置 ==========

        /**
         * SSL 配置（可选，配置文件中不配置则为 null）
         */
        @Valid
        private SslConfig ssl;

        // ========== 各协议配置 ==========

        /**
         * HTTP 协议配置
         */
        @Valid
        private IotHttpConfig http;
        /**
         * WebSocket 协议配置
         */
        @Valid
        private IotWebSocketConfig websocket;

        /**
         * TCP 协议配置
         */
        @Valid
        private IotTcpConfig tcp;
        /** W610 专用 RTU 透传配置，默认关闭。 */
        @Valid
        private W610Config w610;
        /**
         * UDP 协议配置
         */
        @Valid
        private IotUdpConfig udp;

        /**
         * CoAP 协议配置
         */
        @Valid
        private IotCoapConfig coap;

        /**
         * MQTT 协议配置
         */
        @Valid
        private IotMqttConfig mqtt;
        /**
         * EMQX 协议配置
         */
        @Valid
        private IotEmqxConfig emqx;

        /**
         * Modbus TCP Client 协议配置
         */
        @Valid
        private IotModbusTcpClientConfig modbusTcpClient;

        /**
         * Modbus TCP Server 协议配置
         */
        @Valid
        private IotModbusTcpServerConfig modbusTcpServer;

    }

    /**
     * SSL 配置
     */
    @Data
    public static class SslConfig {

        /**
         * 是否启用 SSL
         */
        @NotNull(message = ErrorCodeConstants.SSL_CONFIG_SSL_MESSAGE)
        private Boolean ssl = false;

        /**
         * SSL 证书路径
         */
        @NotEmpty(message = ErrorCodeConstants.SSL_CONFIG_SSL_CERT_PATH_MESSAGE)
        private String sslCertPath;

        /**
         * SSL 私钥路径
         */
        @NotEmpty(message = ErrorCodeConstants.SSL_CONFIG_SSL_KEY_PATH_MESSAGE)
        private String sslKeyPath;

        /**
         * 密钥库（KeyStore）路径
         * <p>
         * 包含客户端自己的证书和私钥，用于向服务端证明身份（双向认证）
         */
        private String keyStorePath;
        /**
         * 密钥库密码
         */
        private String keyStorePassword;

        /**
         * 信任库（TrustStore）路径
         * <p>
         * 包含服务端信任的 CA 证书，用于验证服务端的身份
         */
        private String trustStorePath;
        /**
         * 信任库密码
         */
        private String trustStorePassword;

    }

}
