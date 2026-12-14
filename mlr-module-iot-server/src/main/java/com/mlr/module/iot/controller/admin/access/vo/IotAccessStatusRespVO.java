package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.Data;

/** 目标版本和最近一次报告的实际运行状态。 */
@Data
public class IotAccessStatusRespVO {

    @Schema(description = "目标发布编号")
    private Long releaseId;

    @Schema(description = "实际运行发布编号")
    private Long appliedReleaseId;

    @Schema(description = "网关节点标识")
    private String nodeCode;

    @Schema(description = "网关应用结果，PENDING 表示尚未确认")
    private String status;

    @Schema(description = "应用失败说明")
    private String error;

    @Schema(description = "网关正在维护的连接数")
    private Integer activeConnections;

    @Schema(description = "最近一次运行回报时间")
    private LocalDateTime updatedAt;

    /** 仅当前运行快照内可见设备的采集状态。 */
    private java.util.List<com.mlr.module.iot.core.biz.dto.IotAccessDeviceStatsDTO> devices;
}
