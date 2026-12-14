package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 查询接入网关。 */
@Data
@Schema(description = "接入网关响应")
public class IotAccessGatewayRespVO {

    @Schema(description = "档案自增编号")
    private Long id;

    @Schema(description = "接入网关名称")
    private String name;

    @Schema(description = "是否启用")
    private Boolean enabled;

    @Schema(description = "引用的网络组件")
    private Long networkId;

    @Schema(description = "引用的协议版本")
    private Long protocolId;

    @Schema(description = "读请求超时，单位毫秒")
    private Long requestTimeoutMillis;

    @Schema(description = "允许新连接对齐首个校验通过的 RTU 帧")
    private Boolean resyncOnConnect;

    @Schema(description = "是否允许同站半帧只读补读一次")
    private Boolean partialReadRetry;

    @Schema(description = "当前期望网关应用的发布记录编号")
    private Long activeReleaseId;

    @Schema(description = "当前数据权限内可见的网络组件名称")
    private String networkName;

    @Schema(description = "当前数据权限内可见的协议名")
    private String protocolName;

    @Schema(description = "草稿待发布，独立于已发布版本的状态")
    private Boolean draftPending;
    @Schema(description = "监听端口")
    private Integer port;
    @Schema(description = "目标节点")
    private String nodeCode;
    @Schema(description = "最近一次发布运行状态")
    private String runtimeStatus;
    @Schema(description = "最近确认的运行版本")
    private Long appliedReleaseId;
    @Schema(description = "运行回执内当前用户可见的设备数")
    private Integer deviceCount;
    @Schema(description = "设备档案中在线的设备数")
    private Integer onlineCount;
    @Schema(description = "最近属性入库时间，毫秒")
    private Long storedAt;
    @Schema(description = "可见设备各自最近最多32轮的总轮数")
    private Integer sampledPolls;
    @Schema(description = "已入库的逻辑轮询总数")
    private Integer storedPolls;
}
