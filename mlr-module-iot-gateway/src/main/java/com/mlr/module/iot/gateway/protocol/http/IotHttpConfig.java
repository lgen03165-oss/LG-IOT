package com.mlr.module.iot.gateway.protocol.http;
import lombok.Data;
import lombok.ToString;
import java.util.ArrayList;
import java.util.List;
/** HTTP 协议配置。旧设备兼容必须显式开启并逐台登记。 */
@Data
public class IotHttpConfig {
    private LegacyHttpConfig legacy = new LegacyHttpConfig();
    private CameraHttpConfig camera = new CameraHttpConfig();
    @Data
    public static class CameraHttpConfig {
        private boolean enabled;
        private Long tenantId;
    }
    @Data
    public static class LegacyHttpConfig {
        private boolean enabled;
        private List<Binding> bindings = new ArrayList<>();
    }
    @Data
    public static class Binding {
        private String productKey;
        private String deviceName;
        private Long deviceId;
        private Long tenantId;
        /** 仅匹配实际远端套接字地址，不信任转发头。 */
        private String peerHost;
        @ToString.Exclude
        private String expectedToken;
        /** 缺省查询凭据的迁移值，必须由外部私有配置提供。 */
        @ToString.Exclude
        private String missingTokenValue;
    }
}
