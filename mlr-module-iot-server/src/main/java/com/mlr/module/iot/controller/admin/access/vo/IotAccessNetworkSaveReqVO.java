package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 创建或更新网络组件。 */
@Data
@Schema(description = "网络组件保存请求")
public class IotAccessNetworkSaveReqVO {

    @Schema(description = "档案自增编号")
    @Positive
    private Long id;

    @Schema(description = "网络组件名称")
    @NotBlank @Size(max = 128)
    private String name;

    @Schema(description = "是否启用")
    @NotNull
    private Boolean enabled;

    @Schema(description = "所属部署节点标识")
    @NotBlank @Pattern(regexp = "[A-Za-z0-9_.-]{1,64}")
    private String nodeCode;

    @Schema(description = "传输方式，一期运行端支持 TCP")
    @NotBlank @Pattern(regexp = "tcp")
    private String transport;

    @Schema(description = "网关监听地址")
    @NotBlank @Size(max = 128)
    private String host;

    @Schema(description = "网关监听端口")
    @NotNull @Min(1) @Max(65535)
    private Integer port;
}
