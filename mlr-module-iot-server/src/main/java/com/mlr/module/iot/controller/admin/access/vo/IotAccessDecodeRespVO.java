package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.Map;
import lombok.Data;

/** 返回已通过驱动校验的离线解析结果。 */
@Data
public class IotAccessDecodeRespVO {

    @Schema(description = "校验通过的从站地址")
    private Integer slave;

    @Schema(description = "响应功能码")
    private Integer function;

    @Schema(description = "协议异常码，正常应答为空")
    private Integer exceptionCode;

    @Schema(description = "通过校验的原始帧")
    private String rawHex;

    @Schema(description = "本次调用的协议包版本")
    private String parserVersion;

    @Schema(description = "换算后的属性值")
    private Map<String, BigDecimal> properties;

    /** 实际参与本次解析的快照编号，草稿为空。 */
    private Long releaseId;
    /** 选中设备实际使用的驱动标识。 */
    private String driverKey;

    /** 驱动校验后的寄存器原始字节，非寄存器协议为空。 */
    private String registersHex;
}
