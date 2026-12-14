package com.mlr.module.iot.dal.dataobject.access;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mlr.framework.tenant.core.db.TenantBaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 保存网络组件的可编辑配置。 */
@TableName("iot_network_component")
@KeySequence("iot_network_component_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class IotAccessNetworkDO extends TenantBaseDO {

    /** 档案自增编号。 */
    @TableId
    private Long id;

    /** 网络组件名称。 */
    private String name;

    /** 是否启用。 */
    private Boolean enabled;

    /** 所属部署节点标识。 */
    private String nodeCode;

    /** 传输方式，一期运行端支持 TCP。 */
    private String transport;

    /** 网关监听地址。 */
    private String host;

    /** 网关监听端口。 */
    private Integer port;

    /** 档案归属部门。 */
    private Long deptId;
}
