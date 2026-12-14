package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 现有设备的接入参数，旧设备允许参数暂未登记。 */
@Data
public class IotAccessDeviceRespVO {

    @Schema(description = "业务编号")
    private Long id;

    @Schema(description = "同一网关内的串口链路标识")
    private String connectionKey;

    @Schema(description = "链路源 IPv4")
    private String peerHost;

    @Schema(description = "Modbus 从站地址")
    private Integer slave;

    @Schema(description = "轮询周期，单位毫秒")
    private Long pollIntervalMillis;

    /** 来源地址内的首包前缀，留空时独占该地址。 */
    private String prefixHex;

    /** 仅在注册包模式下消费一次前缀。 */
    private Boolean stripPrefix;

    /** 主动上报不下发轮询，旧版本空值按轮询处理。 */
    private Boolean pushMode;
}
