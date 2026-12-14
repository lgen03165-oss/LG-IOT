package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 查询协议版本。 */
@Data
@Schema(description = "协议版本响应")
public class IotAccessProtocolRespVO {

    @Schema(description = "档案自增编号")
    private Long id;

    @Schema(description = "协议版本名称")
    private String name;

    @Schema(description = "是否启用")
    private Boolean enabled;

    @Schema(description = "传输类型 tcp 或 mqtt")
    private String transport;

    @Schema(description = "协议驱动标识")
    private String driverKey;

    @Schema(description = "协议制品版本")
    private String version;

    @Schema(description = "受信任制品目录下的 JAR 文件名")
    private String artifactKey;

    @Schema(description = "协议制品的 SHA-256")
    private String sha256;
}
