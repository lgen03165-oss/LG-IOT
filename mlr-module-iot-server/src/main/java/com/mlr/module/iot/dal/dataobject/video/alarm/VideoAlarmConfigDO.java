package com.mlr.module.iot.dal.dataobject.video.alarm;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mlr.framework.mybatis.core.dataobject.BaseDO;
import com.mlr.framework.tenant.core.aop.TenantIgnore;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 跨层级读取平台默认配置和本租户配置，范围编号只从服务端获取。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("iot_video_alarm_config")
@TenantIgnore
public class VideoAlarmConfigDO extends BaseDO {
    /** 平台保留编号为零，业务租户必须为正数。 */
    @TableId(type = IdType.INPUT)
    private Long scopeId;
    private Boolean enabled;
    private Boolean snapshotEnabled;
    /** 租户可留空继承平台，零表示长期保留。 */
    private Integer keepDays;
    /** 零表示未落库，首次保存后从一递增。 */
    private Long revision;
    /** 无实时流且没有直连抓图时自动拉流 */
    private Boolean pullOnAlarm;
    /** 自动补录告警后视频 */
    private Boolean alarmRecording;
    /** 回放前置秒数 */
    private Integer beforeSeconds;
    /** 回放后置秒数和告警补录时长 */
    private Integer afterSeconds;
    /** 回放来源优先级 */
    private String sourcePriority;
}
