package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 保存设备的串行链路、站号和轮询配置。 */
@Data
public class IotAccessDeviceSaveReqVO {

    @Schema(description = "业务编号")
    @NotNull @Positive
    private Long id;

    @Schema(description = "同一网关内的串口链路标识")
    @NotBlank @Pattern(regexp = "[A-Za-z0-9_.-]{1,64}")
    private String connectionKey;

    @Schema(description = "链路源 IPv4")
    @NotBlank @Size(max = 45)
    private String peerHost;

    @Schema(description = "Modbus 从站地址")
    @Min(1) @Max(247)
    private Integer slave;

    @Schema(description = "轮询周期，单位毫秒")
    @Min(1001) @Max(86400000)
    private Long pollIntervalMillis;

    /** 来源地址内的首包前缀，留空时独占该地址。 */
    @Pattern(regexp = "(?:[0-9A-Fa-f]{2}){0,64}")
    private String prefixHex;

    /** 仅在注册包模式下消费一次前缀。 */
    private Boolean stripPrefix;

    /** 主动上报不下发轮询，旧版本空值按轮询处理。 */
    private Boolean pushMode;
}
