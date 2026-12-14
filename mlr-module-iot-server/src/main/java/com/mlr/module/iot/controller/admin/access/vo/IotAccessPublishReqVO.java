package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/** 发布指定接入网关的当前草稿。 */
@Data
public class IotAccessPublishReqVO {

    @Schema(description = "业务编号")
    @NotNull @Positive
    private Long id;

    @Schema(description = "操作者确认的启用状态，草稿已变更时要求重新确认")
    @NotNull
    private Boolean enabled;

    @Schema(description = "发布预览返回的配置摘要，变更后须重新确认")
    @NotNull
    @jakarta.validation.constraints.Pattern(regexp = "[a-f0-9]{64}")
    private String fingerprint;
}
