package com.mlr.module.iot.controller.admin.video.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/** 保存单个视频设备或通道的部门归属，编号使用平台档案主键。 */
@Data
@Schema(description = "管理后台 - 视频部门归属")
public class VideoDepartmentSaveReqVO {

    @NotNull
    @Positive
    @Schema(description = "视频设备或通道档案主键", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long id;

    @NotNull
    @Positive
    @Schema(description = "目标 System 部门编号", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long deptId;
}
