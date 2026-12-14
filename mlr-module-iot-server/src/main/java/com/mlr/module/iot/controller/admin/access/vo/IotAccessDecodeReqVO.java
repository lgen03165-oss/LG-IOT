package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 使用所选协议版本离线解析一个完整的设备报文。 */
@Data
public class IotAccessDecodeReqVO {

    @Schema(description = "业务编号")
    @NotNull @Positive
    private Long id;

    @Schema(description = "需验证归属与站号的设备")
    @NotNull @Positive
    private Long deviceId;

    @Schema(description = "完整应答的十六进制文本")
    @NotBlank @Size(max = 16000)
    private String rawHex;

    /** 空值兼容旧客户端，使用目标版本。 */
    @jakarta.validation.constraints.Pattern(regexp = "DRAFT|RUNNING|HISTORY|TARGET")
    private String source;

    /** 仅历史模式指定，必须属于当前网关。 */
    @Positive
    private Long releaseId;
}
