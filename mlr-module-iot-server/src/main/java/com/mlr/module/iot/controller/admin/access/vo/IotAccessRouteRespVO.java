package com.mlr.module.iot.controller.admin.access.vo;

import lombok.Data;

/** 运维按设备核对已保存的 TCP 路由。只展示识别与解析依据，不暴露制品文件。 */
@Data
public class IotAccessRouteRespVO {
    /** 监听端口。 */
    private Integer port;
    /** 设备编号。 */
    private Long deviceId;
    /** 设备标识。 */
    private String deviceName;
    /** 设备所在连接。 */
    private String connectionKey;
    /** 连接源地址。 */
    private String peerHost;
    /** 可选首包字节。 */
    private String prefixHex;
    /** 是否移除首包前缀。 */
    private Boolean stripPrefix;
    /** 实际选中的驱动及版本。 */
    private String driverKey;
    private String version;
    /** 轮询站号，主动上报时为空。 */
    private Integer slave;

    /** 仅经产品权限校验后提供所属产品的链接。 */
    private Long productId;
    /** 已授权的产品名称。 */
    private String productName;
}
