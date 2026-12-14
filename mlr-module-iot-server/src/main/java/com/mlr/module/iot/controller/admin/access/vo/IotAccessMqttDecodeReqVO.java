package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** MQTT 试解析仅使用手工输入，不加载设备凭据。 */
@Data
public class IotAccessMqttDecodeReqVO {
    @Schema(description = "已登记的协议版本编号")
    @NotNull @Positive
    private Long id;

    @Schema(description = "报文对应的设备标识")
    @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,64}")
    private String device;

    @Schema(description = "单条上行 JSON 报文")
    @NotBlank @Size(max = 8192)
    private String payload;
}
