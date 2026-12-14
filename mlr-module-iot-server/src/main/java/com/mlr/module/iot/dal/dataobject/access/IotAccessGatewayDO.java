package com.mlr.module.iot.dal.dataobject.access;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mlr.framework.tenant.core.db.TenantBaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 保存接入网关的可编辑配置。 */
@TableName("iot_access_gateway")
@KeySequence("iot_access_gateway_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class IotAccessGatewayDO extends TenantBaseDO {

    /** 档案自增编号。 */
    @TableId
    private Long id;

    /** 接入网关名称。 */
    private String name;

    /** 是否启用。 */
    private Boolean enabled;

    /** 引用的网络组件。 */
    private Long networkId;

    /** 引用的协议版本。 */
    private Long protocolId;

    /** 读请求超时，单位毫秒。 */
    private Long requestTimeoutMillis;

    /** 允许新连接对齐首个校验通过的 RTU 帧。 */
    private Boolean resyncOnConnect;

    /** 是否允许同站半帧只读补读一次，历史配置缺省关闭。 */
    private Boolean partialReadRetry;

    /** 档案归属部门。 */
    private Long deptId;

    /** 当前期望网关应用的发布记录编号。 */
    private Long activeReleaseId;

    /** 最近一次被节点确认成功应用的版本，包含已确认的停用版本。 */
    private Long lastAppliedReleaseId;

    /** 草稿变更待发布。节点的确认回执不修改该字段。 */
    private Boolean draftPending;
}
