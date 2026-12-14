package com.mlr.module.iot.dal.dataobject.video.platform;

import com.mlr.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.*;

import lombok.Data;
import lombok.EqualsAndHashCode;

/** 共享给上级平台的分组或区域节点。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_platform_organization", autoResultMap = true)
@KeySequence("iot_video_platform_organization_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoPlatformOrganizationDO extends TenantBaseDO {

    /** 共享组织关系主键。 */
    @TableId
    private Long id;
    /** 上级平台主键。 */
    private Long platformId;
    /** 视频组织主键，分组或区域。 */
    private Long organizationId;
    /** 该上级平台内使用的组织编码覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String customGbId;
    /** 该上级平台内使用的组织名称覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String customName;
}
