package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 创建或更新协议版本。 */
@Data
@Schema(description = "协议版本保存请求")
public class IotAccessProtocolSaveReqVO {

    @Schema(description = "档案自增编号")
    @Positive
    private Long id;

    @Schema(description = "协议版本名称")
    @NotBlank @Size(max = 128)
    private String name;

    @Schema(description = "是否启用")
    @NotNull
    private Boolean enabled;

    @Schema(description = "传输类型 tcp 或 mqtt")
    @NotBlank @Pattern(regexp = "tcp|mqtt")
    private String transport = "tcp";

    @Schema(description = "协议驱动标识")
    @NotBlank @Pattern(regexp = "[a-z][a-z0-9-]{0,63}")
    private String driverKey;

    @Schema(description = "协议制品版本")
    @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_.-]{0,63}")
    private String version;

    @Schema(description = "受信任制品目录下的 JAR 文件名")
    @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_.-]{0,175}[.]jar")
    private String artifactKey;

    @Schema(description = "协议制品的 SHA-256")
    @NotBlank @Pattern(regexp = "[A-Fa-f0-9]{64}")
    private String sha256;
}
