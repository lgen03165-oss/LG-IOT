package com.mlr.module.iot.gateway.protocol.access;

import com.mlr.module.iot.core.biz.dto.IotAccessPointDTO;
import lombok.Data;

import java.util.List;

/** 受信任的 TCP 监听配置，允许按来源与首包在不同链路间分流。 */
@Data
public class TcpAccessConfig {
    private boolean enabled;
    private boolean trustedIngressVerified;
    // 串口网关可能把断线前的残帧带到新连接，按现场验证结果启用首帧同步。
    private boolean resyncOnConnect;
    /** 允许支持半帧识别的协议单次重发原始读取，默认关闭。 */
    private boolean partialReadRetry;
    private String host = "127.0.0.1";
    private long requestTimeoutMillis = 3000;
    private List<Binding> bindings = List.of();

    /** 单个链路从站的设备归属、轮询周期和发布点位。 */
    @Data
    public static class Binding {
        private String connectionKey;
        private String peerHost;
        /** 注册包或首报文的十六进制前缀，不配置时按来源直连。 */
        private String prefixHex;
        private boolean stripPrefix;
        private boolean pushMode;
        private Long tenantId;
        private Long deviceId;
        private String productKey;
        private String deviceName;
        private int slave;
        // 必须逐设备明确配置，不能使用产品默认值或告警抖动时间。
        private long pollIntervalMillis;
        /** 平台发布的点位映射，旧 YAML 留空时沿用驱动默认属性。 */
        private List<IotAccessPointDTO> mappings = List.of();
    }
}
