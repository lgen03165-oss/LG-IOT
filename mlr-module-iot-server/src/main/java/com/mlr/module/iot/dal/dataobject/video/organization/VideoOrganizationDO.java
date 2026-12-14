package com.mlr.module.iot.dal.dataobject.video.organization;

import com.mlr.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.time.LocalDateTime;
import java.util.Map;

/** 视频组织，归属当前租户。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_organization", autoResultMap = true)
@KeySequence("iot_video_organization_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoOrganizationDO extends TenantBaseDO {
    /** 组织主键。 */
    @TableId
    private Long id;
    /** 父组织主键，NULL表示根。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long parentId;
    /** 组织类型GROUP分组或REGION区域。 */
    private String kind;
    /** 租户内同类型组织编码。 */
    private String code;
    /** 组织名称。 */
    private String name;
    /** 显示顺序。 */
    private Integer sort;
    /** 逐字段保留的来源元数据。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> extra;
}
