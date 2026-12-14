package com.mlr.module.iot.gateway.protocol.mqtt;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * IoT 网关 MQTT 协议配置
 *
 * @author 芋道源码
 */
@Data
public class IotMqttConfig {

    /**
     * 最大消息大小（字节）
     */
    @NotNull(message = "最大消息大小不能为空")
    @Min(value = 1024, message = "最大消息大小不能小于 1024 字节")
    private Integer maxMessageSize = 8192;

    /**
     * 连接超时时间（秒）
     */
    @NotNull(message = "连接超时时间不能为空")
    @Min(value = 1, message = "连接超时时间不能小于 1 秒")
    private Integer connectTimeoutSeconds = 60;

    /** 银尔达专用免密入口，默认关闭，不影响其他产品认证。 */
    private YinerdaConfig yinerda = new YinerdaConfig();

    @Data
    public static class YinerdaConfig {
        private boolean enabled = false;
        private boolean anonymousEnabled = false;
        /** 默认只收发读请求和状态，写权限另行开启。 */
        private boolean controlEnabled;
        /** 可选外部制品，三个字段须同时提供。 */
        private String artifactKey;
        private String sha256;
        private String version;
        private String productKey;
        private Long tenantId;
        private String topicPrefix = "1320e5dde8";
        /** 已登记的十五位 IMEI；空白名单不接受任何设备。 */
        private java.util.Set<String> deviceNames = new java.util.LinkedHashSet<>();
    }

}
