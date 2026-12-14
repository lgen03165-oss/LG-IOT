package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

/**
 * IoT 设备信息查询 Request DTO
 *
 * @author 芋道源码
 */
@Data
public class IotDeviceGetReqDTO {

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

    /** 直接按目标租户和设备编号或产品标识与设备名查档，默认沿用缓存。 */
    private Boolean fresh;
    /** 权威读取的目标租户，必须显式指定并与设备、产品归属一致。 */
    private Long tenantId;

}
