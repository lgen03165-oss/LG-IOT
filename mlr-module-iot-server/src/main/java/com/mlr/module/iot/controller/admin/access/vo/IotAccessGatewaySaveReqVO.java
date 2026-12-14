package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 创建或更新接入网关。 */
@Data
@Schema(description = "接入网关保存请求")
public class IotAccessGatewaySaveReqVO {

    @Schema(description = "档案自增编号")
    @Positive
    private Long id;

    @Schema(description = "接入网关名称")
    @NotBlank @Size(max = 128)
    private String name;

    @Schema(description = "是否启用")
    @NotNull
    private Boolean enabled;

    @Schema(description = "引用的网络组件")
    @NotNull @Positive
    private Long networkId;

    @Schema(description = "引用的协议版本")
    @NotNull @Positive
    private Long protocolId;

    @Schema(description = "读请求超时，单位毫秒")
    @Min(100) @Max(60000)
    private Long requestTimeoutMillis;

    @Schema(description = "允许新连接对齐首个校验通过的 RTU 帧")
    private Boolean resyncOnConnect;

    @Schema(description = "是否允许同站半帧只读补读一次")
    private Boolean partialReadRetry;
}
