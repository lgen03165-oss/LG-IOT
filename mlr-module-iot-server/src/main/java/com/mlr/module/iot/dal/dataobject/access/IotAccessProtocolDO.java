package com.mlr.module.iot.dal.dataobject.access;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mlr.framework.tenant.core.db.TenantBaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 保存协议版本的可编辑配置。 */
@TableName("iot_protocol_definition")
@KeySequence("iot_protocol_definition_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class IotAccessProtocolDO extends TenantBaseDO {

    /** 档案自增编号。 */
    @TableId
    private Long id;

    /** 协议版本名称。 */
    private String name;

    /** 是否启用。 */
    private Boolean enabled;

    /** 协议适用的传输类型，登记后不可切换。 */
    private String transport;

    /** 协议驱动标识。 */
    private String driverKey;

    /** 协议制品版本。 */
    private String version;

    /** 受信任制品目录下的 JAR 文件名。 */
    private String artifactKey;

    /** 协议制品的 SHA-256。 */
    private String sha256;

    /** 档案归属部门。 */
    private Long deptId;
}
