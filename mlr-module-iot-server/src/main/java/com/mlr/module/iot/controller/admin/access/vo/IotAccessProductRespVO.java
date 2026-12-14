package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 产品当前保存的接入网关和可用于试解析的设备。 */
@Data
public class IotAccessProductRespVO {

    @Schema(description = "产品编号")
    private Long id;

    @Schema(description = "产品已登记的部门编号")
    private Long deptId;

    @Schema(description = "产品或其设备是否仍有待补登的部门归属")
    private boolean departmentPending;

    @Schema(description = "当前选择的接入网关编号")
    private Long gatewayId;

    @Schema(description = "已有站号配置的一台设备编号")
    private Long sampleDeviceId;
    @Schema(description = "产品寄存器映射，空列表使用驱动默认点位")
    private java.util.List<IotAccessPointRespVO> mappings;

    /** 产品专用协议版本，未指定时继承网关默认协议。 */
    private Long accessProtocolId;

    /** 只读功能码，全部读取参数为空时沿用协议默认值。 */
    private Integer readFunction;
    /** 读取首地址，从零计数。 */
    private Integer readStart;
    /** 连续读取的寄存器个数。 */
    private Integer readCount;
}
