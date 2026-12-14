package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/** 将产品关联至接入网关，空网关编号表示解除绑定。 */
@Data
public class IotAccessProductSaveReqVO {

    @Schema(description = "业务编号")
    @NotNull @Positive
    private Long id;

    @Schema(description = "接入网关编号")
    @Positive
    private Long gatewayId;
    @Schema(description = "产品寄存器映射，空列表使用驱动默认点位")
    private java.util.List<com.mlr.module.iot.core.biz.dto.IotAccessPointDTO> mappings;

    /** 产品专用协议版本，未指定时继承网关默认协议。 */
    @Positive
    private Long accessProtocolId;

    /** 只读功能码，全部读取参数为空时沿用协议默认值。 */
    private Integer readFunction;
    /** 读取首地址，从零计数。 */
    private Integer readStart;
    /** 连续读取的寄存器个数。 */
    private Integer readCount;
}
