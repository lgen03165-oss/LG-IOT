package com.mlr.module.iot.service.access;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/** 只读取服务端与网关共用部署文件中的 W610 设备标识，不据此认定端口已监听。 */
@Component
@ConfigurationProperties(prefix = "mlr.iot.gateway")
@Data
public class IotDeploymentProperties {
    /** 原配置中的协议列表。 */
    private List<Listener> protocols = List.of();

    /** 设备接入监听配置。 */
    @Data
    public static class Listener {
        /** 部署是否启用。 */
        private boolean enabled;
        /** 传输协议。 */
        private String protocol;
        /** 配置端口。 */
        private Integer port;
        /** 仅接收 W610 所需字段。 */
        private Serial w610;
    }

    /** 串口网关设备清单。 */
    @Data
    public static class Serial {
        /** 已启用才可展示。 */
        private boolean enabled;
        /** 从站关联。 */
        private List<Station> bindings = List.of();
    }

    /** 校验部署归属需要的最小字段。 */
    @Data
    public static class Station {
        /** 租户。 */
        private Long tenantId;
        /** 设备。 */
        private Long deviceId;
        /** 站号。 */
        private Integer slave;
    }
}
