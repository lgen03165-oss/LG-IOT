package com.mlr.module.iot.dal.mysql.video.alarm;

import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmConfigDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 每个范围只有一条记录，按修订号防止管理员相互覆盖。 */
@Mapper
public interface VideoAlarmConfigMapper extends BaseMapperX<VideoAlarmConfigDO> {

    /** 首次设置通过主键竞争，已存在时仅允许覆盖读取时的版本。 */
    @Insert("""
            INSERT INTO iot_video_alarm_config
                (scope_id, enabled, snapshot_enabled, keep_days, pull_on_alarm, alarm_recording,
                 before_seconds, after_seconds, source_priority, creator, updater)
            VALUES (#{row.scopeId}, #{row.enabled}, #{row.snapshotEnabled}, #{row.keepDays},
                COALESCE(#{row.pullOnAlarm}, false),
                COALESCE(#{row.alarmRecording}, false),
                COALESCE(#{row.beforeSeconds}, 10),
                COALESCE(#{row.afterSeconds}, 10),
                COALESCE(#{row.sourcePriority}, 'CLOUD_FIRST'),
                #{actor}, #{actor})
            ON CONFLICT (scope_id) DO UPDATE SET enabled = EXCLUDED.enabled,
                snapshot_enabled = EXCLUDED.snapshot_enabled, keep_days = EXCLUDED.keep_days,
                pull_on_alarm = COALESCE(#{row.pullOnAlarm}, iot_video_alarm_config.pull_on_alarm),
                alarm_recording = COALESCE(#{row.alarmRecording}, iot_video_alarm_config.alarm_recording),
                before_seconds = COALESCE(#{row.beforeSeconds}, iot_video_alarm_config.before_seconds),
                after_seconds = COALESCE(#{row.afterSeconds}, iot_video_alarm_config.after_seconds),
                source_priority = COALESCE(#{row.sourcePriority}, iot_video_alarm_config.source_priority),
                updater = EXCLUDED.updater, update_time = CURRENT_TIMESTAMP,
                revision = iot_video_alarm_config.revision + 1
            WHERE iot_video_alarm_config.revision = #{row.revision}
            """)
    int saveIfCurrent(@Param("row") VideoAlarmConfigDO row, @Param("actor") String actor);
}
