package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

/**
 * IoT 设备信息 Response DTO
 *
 * @author 芋道源码
 */
@Data
public class IotDeviceRespDTO {

    /**
     * 设备编号
     */
    private Long id;
    /**
     * 产品标识
     */
    private String productKey;
    /**
     * 设备名称
     */
    private String deviceName;
    /**
     * 租户编号
     */
    private Long tenantId;
    /** 仅权威查询返回设备接入配置，包含内部认证凭据。 */
    @lombok.ToString.Exclude
    private String config;

    // ========== 产品相关字段 ==========

    /**
     * 产品编号
     */
    private Long productId;
    /**
     * 协议类型
     */
    private String protocolType;
    /**
     * 序列化类型
     */
    private String serializeType;

    /** 本次设备及产品均通过目标租户下的直接查询确认；旧响应缺省为空。 */
    private Boolean authoritative;

}
