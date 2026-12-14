package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

/** 受信任协议网关针对目标版本上报的实际应用结果。 */
@Data
public class IotAccessRuntimeStatusDTO {
    /** 接入网关编号。 */
    private Long gatewayId;

    /** 本次确认的目标发布版本。 */
    private Long releaseId;

    /** 当前实际运行版本，空值表示没有数据库版本正在运行。 */
    private Long appliedReleaseId;

    /** 上报运行状态的部署节点。 */
    private String nodeCode;

    /** 实际执行应用或停止操作的租约实例标识。 */
    private String instanceId;

    /** APPLIED、FAILED 或 STOPPED。 */
    private String status;

    /** 由节点提供的简短失败说明。 */
    private String error;

    /** 当前版本的已接管连接数。 */
    private Integer activeConnections;

    /** 仅当前运行快照内可见设备的采集状态。 */
    private java.util.List<com.mlr.module.iot.core.biz.dto.IotAccessDeviceStatsDTO> devices;
}
