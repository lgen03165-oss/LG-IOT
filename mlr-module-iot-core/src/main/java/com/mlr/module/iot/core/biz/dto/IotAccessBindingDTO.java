package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

/** 接入网关发布快照中的串口链路和设备绑定。 */
@Data
public class IotAccessBindingDTO {
    /** 网关内的链路标识。 */
    private String connectionKey;

    /** 允许建立此链路的已确认源 IPv4。 */
    private String peerHost;

    /** 所属租户编号。 */
    private Long tenantId;

    /** 现有 IoT 设备编号。 */
    private Long deviceId;

    /** 授权设备所属产品的标识。 */
    private String productKey;

    /** 设备标识。 */
    private String deviceName;

    /** 同一串行链路内的 Modbus 从站地址。 */
    private Integer slave;

    /** 该设备的读轮询周期，单位毫秒。 */
    private Long pollIntervalMillis;
    /** 设备所属产品在发布时生效的点位映射，空值使用驱动默认点位。 */
    private java.util.List<IotAccessPointDTO> mappings;

    /** 来源地址内的首包前缀，留空时独占该地址。 */
    private String prefixHex;

    /** 仅在注册包模式下消费一次前缀。 */
    private Boolean stripPrefix;

    /** 主动上报不下发轮询，旧版本空值按轮询处理。 */
    private Boolean pushMode;

    /** 产品专用协议，缺省时沿用发布快照中的网关默认制品。 */
    private IotAccessArtifactDTO artifact;

    /** 只读功能码，全部读取参数为空时沿用协议默认值。 */
    private Integer readFunction;
    /** 读取首地址，从零计数。 */
    private Integer readStart;
    /** 连续读取的寄存器个数。 */
    private Integer readCount;
}
