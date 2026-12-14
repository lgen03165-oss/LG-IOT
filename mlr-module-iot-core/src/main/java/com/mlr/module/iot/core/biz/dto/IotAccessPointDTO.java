package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

import java.math.BigDecimal;

/** 配置一项读取自 协议寄存器的物模型数值属性。 */
@Data
public class IotAccessPointDTO {

    /** 产品物模型属性标识。 */
    private String identifier;

    /** 从本次读请求的起始地址计算的寄存器下标。 */
    private Integer registerAddress;

    /** 按位宽和符号解释寄存器原值。 */
    private String dataType;

    /** 物模型数值所需的字节排列。 */
    private String byteOrder;

    /** 原值乘以此倍率得到物模型属性值。 */
    private BigDecimal scale;
}
