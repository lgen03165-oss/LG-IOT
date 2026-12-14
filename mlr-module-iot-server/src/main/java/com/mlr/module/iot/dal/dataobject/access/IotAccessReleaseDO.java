package com.mlr.module.iot.dal.dataobject.access;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mlr.framework.tenant.core.db.TenantBaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 不可变的可回滚接入配置记录。 */
@TableName("iot_access_release")
@KeySequence("iot_access_release_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class IotAccessReleaseDO extends TenantBaseDO {

    /** 发布编号。 */
    @TableId
    private Long id;

    /** 拥有此快照的接入网关编号。 */
    private Long gatewayId;

    /** 包含协议制品与设备绑定的生效配置 JSON。 */
    private String snapshot;

    /** 快照所属部门。 */
    private Long deptId;
}
