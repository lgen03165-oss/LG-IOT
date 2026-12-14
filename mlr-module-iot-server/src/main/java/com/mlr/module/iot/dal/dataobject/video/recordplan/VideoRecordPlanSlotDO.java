package com.mlr.module.iot.dal.dataobject.video.recordplan;

import com.mlr.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.time.LocalDateTime;
import java.util.Map;

/** 视频录像计划时段，归属当前租户。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_record_plan_slot", autoResultMap = true)
@KeySequence("iot_video_record_plan_slot_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoRecordPlanSlotDO extends TenantBaseDO {
    /** 计划时段主键。 */
    @TableId
    private Long id;
    /** 同租户录像计划主键。 */
    private Long planId;
    /** 周一1至周日7。 */
    private Integer weekDay;
    /** 当天开始分钟，0至1439，包含。 */
    private Integer startMinute;
    /** 当天结束分钟，1至1440，不包含。 */
    private Integer endMinute;
    /** 迁移来源与旧时段边界记录。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> extra;
}
