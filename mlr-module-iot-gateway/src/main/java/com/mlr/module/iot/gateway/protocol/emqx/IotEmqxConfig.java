package com.mlr.module.iot.gateway.protocol.emqx;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * IoT EMQX 协议配置
 *
 * @author 芋道源码
 */
@Data
public class IotEmqxConfig {

    // ========== MQTT Client 配置（连接 EMQX Broker） ==========

    /**
     * MQTT 服务器地址
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_HOST_MESSAGE)
    private String mqttHost;

    /**
     * MQTT 服务器端口（默认：1883）
     */
    @NotNull(message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_PORT_MESSAGE)
    private Integer mqttPort = 1883;

    /**
     * MQTT 用户名
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_USERNAME_MESSAGE)
    private String mqttUsername;

    /**
     * MQTT 密码
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_PASSWORD_MESSAGE)
    private String mqttPassword;

    /**
     * MQTT 客户端的 SSL 开关
     */
    @NotNull(message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_SSL_MESSAGE)
    private Boolean mqttSsl = false;

    /**
     * MQTT 客户端 ID
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_CLIENT_ID_MESSAGE)
    private String mqttClientId;

    /**
     * MQTT 订阅的主题
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_TOPICS_MESSAGE)
    private List<@NotEmpty(message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_TOPICS_MESSAGE) String> mqttTopics;

    /**
     * 默认 QoS 级别
     * <p>
     * 0 - 最多一次
     * 1 - 至少一次
     * 2 - 刚好一次
     */
    @NotNull(message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_QOS_MESSAGE)
    @Min(value = 0, message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_QOS_MESSAGE_2)
    @Max(value = 2, message = ErrorCodeConstants.IOT_EMQX_CONFIG_MQTT_QOS_MESSAGE_3)
    private Integer mqttQos = 1;

    /**
     * 连接超时时间（秒）
     */
    @NotNull(message = ErrorCodeConstants.RPC_PROPERTIES_CONNECT_TIMEOUT_MESSAGE)
    @Min(value = 1, message = ErrorCodeConstants.IOT_EMQX_CONFIG_CONNECT_TIMEOUT_SECONDS_MESSAGE)
    private Integer connectTimeoutSeconds = 10;

    /**
     * 重连延迟时间（毫秒）
     */
    @NotNull(message = ErrorCodeConstants.IOT_EMQX_CONFIG_RECONNECT_DELAY_MS_MESSAGE)
    @Min(value = 0, message = ErrorCodeConstants.IOT_EMQX_CONFIG_RECONNECT_DELAY_MS_MESSAGE_2)
    private Long reconnectDelayMs = 5000L;

    /**
     * 是否启用 Clean Session (清理会话)
     * true: 每次连接都是新会话，Broker 不保留离线消息和订阅关系。
     * 对于网关这类“永远在线”且会主动重新订阅的应用，建议为 true。
     */
    @NotNull(message = ErrorCodeConstants.IOT_EMQX_CONFIG_CLEAN_SESSION_MESSAGE)
    private Boolean cleanSession = true;

    /**
     * 心跳间隔（秒）
     * 用于保持连接活性，及时发现网络中断。
     */
    @NotNull(message = ErrorCodeConstants.IOT_EMQX_CONFIG_KEEP_ALIVE_INTERVAL_SECONDS_MESSAGE)
    @Min(value = 1, message = ErrorCodeConstants.IOT_EMQX_CONFIG_KEEP_ALIVE_INTERVAL_SECONDS_MESSAGE_2)
    private Integer keepAliveIntervalSeconds = 60;

    /**
     * 最大未确认消息队列大小
     * 限制已发送但未收到 Broker 确认的 QoS 1/2 消息数量，用于流量控制。
     */
    @NotNull(message = ErrorCodeConstants.IOT_EMQX_CONFIG_MAX_INFLIGHT_QUEUE_MESSAGE)
    @Min(value = 1, message = ErrorCodeConstants.IOT_EMQX_CONFIG_MAX_INFLIGHT_QUEUE_MESSAGE_2)
    private Integer maxInflightQueue = 10000;

    /**
     * 是否信任所有 SSL 证书
     * 警告：此配置会绕过证书验证，仅建议在开发和测试环境中使用！
     * 在生产环境中，应设置为 false，并配置正确的信任库。
     */
    @NotNull(message = ErrorCodeConstants.IOT_EMQX_CONFIG_TRUST_ALL_MESSAGE)
    private Boolean trustAll = false;

    // ========== MQTT Will / SSL 高级配置 ==========

    /**
     * 遗嘱消息配置 (用于网关异常下线时通知其他系统)
     */
    @Valid
    private Will will = new Will();

    /**
     * 高级 SSL/TLS 配置 (用于生产环境)
     */
    @Valid
    private Ssl sslOptions = new Ssl();

    // ========== HTTP Hook 配置（网关提供给 EMQX 调用） ==========

    /**
     * HTTP Hook 服务配置（用于 /mqtt/auth、/mqtt/event）
     */
    @Valid
    private Http http = new Http();

    /**
     * 遗嘱消息 (Last Will and Testament)
     */
    @Data
    public static class Will {

        /**
         * 是否启用遗嘱消息
         */
        private boolean enabled = false;
        /**
         * 遗嘱消息主题
         */
        private String topic;
        /**
         * 遗嘱消息内容
         */
        private String payload;
        /**
         * 遗嘱消息 QoS 等级
         */
        @Min(value = 0, message = ErrorCodeConstants.WILL_QOS_MESSAGE)
        @Max(value = 2, message = ErrorCodeConstants.WILL_QOS_MESSAGE_2)
        private Integer qos = 1;
        /**
         * 遗嘱消息是否作为保留消息发布
         */
        private boolean retain = true;

    }

    /**
     * 高级 SSL/TLS 配置
     */
    @Data
    public static class Ssl {

        /**
         * 密钥库（KeyStore）路径，例如：classpath:certs/client.jks
         * 包含客户端自己的证书和私钥，用于向服务端证明身份（双向认证）。
         */
        private String keyStorePath;
        /**
         * 密钥库密码
         */
        private String keyStorePassword;
        /**
         * 信任库（TrustStore）路径，例如：classpath:certs/trust.jks
         * 包含服务端信任的 CA 证书，用于验证服务端的身份，防止中间人攻击。
         */
        private String trustStorePath;
        /**
         * 信任库密码
         */
        private String trustStorePassword;

    }

    /**
     * HTTP Hook 服务 SSL 配置
     */
    @Data
    public static class Http {

        /**
         * 是否启用 SSL
         */
        private Boolean sslEnabled = false;

        /**
         * SSL 证书路径
         */
        private String sslCertPath;

        /**
         * SSL 私钥路径
         */
        private String sslKeyPath;

    }

}
