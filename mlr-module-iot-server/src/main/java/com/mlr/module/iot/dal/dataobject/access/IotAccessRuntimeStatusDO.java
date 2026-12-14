package com.mlr.module.iot.dal.dataobject.access;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mlr.framework.tenant.core.db.TenantBaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 协议节点最近一次上报的配置应用结果。 */
@TableName("iot_access_runtime_status")
@KeySequence("iot_access_runtime_status_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class IotAccessRuntimeStatusDO extends TenantBaseDO {

    /** 运行状态编号。 */
    @TableId
    private Long id;

    /** 接入网关编号。 */
    private Long gatewayId;

    /** 被确认的目标发布编号。 */
    private Long releaseId;

    /** 实际运行的数据库发布编号，空表示无生效数据库版本。 */
    private Long appliedReleaseId;

    /** 上报部署节点。 */
    private String nodeCode;

    /** 上报实际状态时持有的租约实例，迁移前的历史回执为空。 */
    private String instanceId;

    /** 目标版本应用结果。 */
    private String status;

    /** 失败原因。 */
    private String error;

    /** 运行中的连接数。 */
    private Integer activeConnections;

    /** 接入网关所属部门。 */
    private Long deptId;

    /** 当前实例最近回报的设备采集统计 JSON，未运行时为空。 */
    private String deviceStats;
}
