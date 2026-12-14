package com.mlr.module.iot.controller.admin.video.platform.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** 级联共享关系的公共展示字段，沿用已发布的标识及审计字段。 */
@Data
public abstract class VideoPlatformShareRespVO {

    @Schema(description = "共享记录编号")
    private Long id;

    @Schema(description = "级联平台编号")
    private Long platformId;

    @Schema(description = "对外覆盖的国标编码")
    private String customGbId;

    @Schema(description = "对外覆盖的名称")
    private String customName;

    @Schema(description = "共享关系所属租户")
    private Long tenantId;

    @Schema(description = "关系创建时间")
    private LocalDateTime createTime;

    @Schema(description = "最后更新时间")
    private LocalDateTime updateTime;

    @Schema(description = "创建者编号")
    private String creator;

    @Schema(description = "最后更新者编号")
    private String updater;

    @Schema(description = "逻辑删除标记")
    private Boolean deleted;

}
