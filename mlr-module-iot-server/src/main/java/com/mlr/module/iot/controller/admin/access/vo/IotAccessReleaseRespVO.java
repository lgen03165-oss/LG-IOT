package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.Data;

/** 接入网关的不可变发布记录。 */
@Data
public class IotAccessReleaseRespVO {

    @Schema(description = "发布编号")
    private Long id;

    @Schema(description = "接入网关编号")
    private Long gatewayId;

    @Schema(description = "发布配置快照")
    private String snapshot;

    @Schema(description = "发布时间")
    private LocalDateTime createTime;

    @Schema(description = "是否是当前目标发布")
    private Boolean active;
}
