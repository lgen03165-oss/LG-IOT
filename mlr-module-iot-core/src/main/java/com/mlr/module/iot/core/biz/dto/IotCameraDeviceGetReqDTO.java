package com.mlr.module.iot.core.biz.dto;
import lombok.Data;
/** 目标租户的HTTP相机外部标识查询。 */
@Data
public class IotCameraDeviceGetReqDTO {
    private Long tenantId;
    private String externalId;
}
