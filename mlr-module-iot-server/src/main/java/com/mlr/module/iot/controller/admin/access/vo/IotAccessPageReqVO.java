package com.mlr.module.iot.controller.admin.access.vo;

import com.mlr.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 按名称筛选网关接入档案。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class IotAccessPageReqVO extends PageParam {

    @Schema(description = "名称关键字")
    @Size(max = 128)
    private String name;
}
