package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/** 恢复指定接入网关的一次历史发布。 */
@Data
public class IotAccessRollbackReqVO {

    @Schema(description = "业务编号")
    @NotNull @Positive
    private Long id;

    @Schema(description = "历史发布编号")
    @NotNull @Positive
    private Long releaseId;
}
