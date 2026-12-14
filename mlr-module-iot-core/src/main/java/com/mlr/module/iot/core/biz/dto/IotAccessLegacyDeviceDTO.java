package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

/** 一条旧 W610 YAML 设备绑定，用于同时核对设备归属和入口占用。 */
@Data
public class IotAccessLegacyDeviceDTO {

    /** IoT 设备的业务编号。 */
    private Long deviceId;

    /** 旧配置登记的设备租户，由后端核对真实设备档案。 */
    private Long tenantId;

    /** 旧 W610 监听端口。 */
    private Integer port;
}
