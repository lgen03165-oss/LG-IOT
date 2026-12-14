package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 管理端点位配置，倍率以普通十进制文本往返以保留精度。 */
@Data
public class IotAccessPointRespVO {

    @Schema(description = "产品物模型属性标识")
    private String identifier;

    @Schema(description = "寄存器起点")
    private Integer registerAddress;

    @Schema(description = "寄存器数据类型")
    private String dataType;

    @Schema(description = "寄存器字节序")
    private String byteOrder;

    @Schema(description = "未舍入的十进制倍率文本")
    private String scale;
}
