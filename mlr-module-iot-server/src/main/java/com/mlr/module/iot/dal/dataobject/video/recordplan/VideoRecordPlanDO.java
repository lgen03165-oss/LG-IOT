package com.mlr.module.iot.dal.dataobject.video.recordplan;

import com.mlr.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.time.LocalDateTime;
import java.util.Map;

/** 视频录像计划，归属当前租户。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_record_plan", autoResultMap = true)
@KeySequence("iot_video_record_plan_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoRecordPlanDO extends TenantBaseDO {
    /** 录像计划主键。 */
    @TableId
    private Long id;
    /** 计划名称。 */
    private String name;
    /** 管理配置是否启用。 */
    private Boolean enabled;
    /** 是否同时抓图。 */
    private Boolean snapshotEnabled;
    /** 逐字段保留的来源元数据。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> extra;
}
