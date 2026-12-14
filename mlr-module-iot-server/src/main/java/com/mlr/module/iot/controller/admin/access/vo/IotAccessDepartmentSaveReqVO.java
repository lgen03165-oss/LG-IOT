package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/** 管理员为迁入产品和未登记设备确认首次部门归属。 */
@Data
public class IotAccessDepartmentSaveReqVO {

    @Schema(description = "产品编号")
    @NotNull @Positive
    private Long id;

    @Schema(description = "确认归属的部门编号")
    @NotNull @Positive
    private Long deptId;
}
