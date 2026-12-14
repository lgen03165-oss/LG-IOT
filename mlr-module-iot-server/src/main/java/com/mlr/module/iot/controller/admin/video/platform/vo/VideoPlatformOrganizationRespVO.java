package com.mlr.module.iot.controller.admin.video.platform.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 上级平台配置的共享组织与对外字段。 */
@Schema(description = "管理后台 - 上级平台共享组织")
@Data
@EqualsAndHashCode(callSuper = true)
public class VideoPlatformOrganizationRespVO extends VideoPlatformShareRespVO {

    @Schema(description = "组织编号")
    private Long organizationId;

}
