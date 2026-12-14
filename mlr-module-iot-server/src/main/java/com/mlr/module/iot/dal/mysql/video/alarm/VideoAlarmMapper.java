package com.mlr.module.iot.dal.mysql.video.alarm;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/** 视频告警访问；租户由框架拦截器保证，查询条件只表达业务筛选。 */
@Mapper
public interface VideoAlarmMapper extends BaseMapperX<VideoAlarmDO> {

    /** 只在短事务内复核当前租户告警，逻辑删除由框架过滤。 */
    default VideoAlarmDO selectSnapshotForUpdate(Long id, Long tenantId) {
        return selectOne(new LambdaQueryWrapperX<VideoAlarmDO>()
                .eq(VideoAlarmDO::getId, id).eq(VideoAlarmDO::getTenantId, tenantId).last("FOR UPDATE"));
    }

    /** 分批读取待处理候选，只用于可信定时对账，不自动重抓或重发通知。 */
    default java.util.List<VideoAlarmDO> selectSnapshotPendingCandidates(long afterId, int limit) {
        return selectList(new LambdaQueryWrapperX<VideoAlarmDO>()
                .gt(VideoAlarmDO::getId, afterId).like(VideoAlarmDO::getExtra, "PENDING")
                .orderByAsc(VideoAlarmDO::getId).last("LIMIT " + Math.max(1, Math.min(128, limit))));
    }

    /** 设备锁内查询国标重送，按租户和时间缩小范围后匹配原始报文序号。 */
    default Long selectReportedAlarm(VideoAlarmDO value, String sequence) {
        var query = new LambdaQueryWrapperX<VideoAlarmDO>()
                .select(VideoAlarmDO::getId)
                .eq(VideoAlarmDO::getTenantId, value.getTenantId())
                .eq(VideoAlarmDO::getDeviceId, value.getDeviceId())
                .eq(VideoAlarmDO::getChannelId, value.getChannelId())
                .eq(VideoAlarmDO::getSourceDeviceCode, value.getSourceDeviceCode())
                .eq(VideoAlarmDO::getSourceChannelCode, value.getSourceChannelCode())
                .eq(VideoAlarmDO::getAlarmTime, value.getAlarmTime())
                .apply("jsonb_extract_path_text(CAST(extra AS jsonb), 'SN') = {0}", sequence)
                .last("LIMIT 1");
        VideoAlarmDO previous = selectOne(query);
        return previous == null ? null : previous.getId();
    }

    /** 分页查询告警。 */
    default PageResult<VideoAlarmDO> selectPage(VideoAlarmPageReqVO req) {
        var query = new LambdaQueryWrapperX<VideoAlarmDO>()
                        .eqIfPresent(VideoAlarmDO::getDeviceId, req.getDeviceId())
                        .eqIfPresent(VideoAlarmDO::getChannelId, req.getChannelId())
                        .eqIfPresent(VideoAlarmDO::getAlarmPriority, req.getAlarmPriority())
                        .eqIfPresent(VideoAlarmDO::getAlarmMethod, req.getAlarmMethod())
                        .eqIfPresent(VideoAlarmDO::getHandled, req.getHandled())
                        .betweenIfPresent(VideoAlarmDO::getAlarmTime, req.getAlarmTime())
                        .orderByDesc(VideoAlarmDO::getAlarmTime)
                        .orderByDesc(VideoAlarmDO::getId);
        if (req.getTargetType() != null) {
            // 原扩展字段可同时包含PERSON,VEHICLE；按完整类型匹配，先筛选再计数及分页。
            var type = com.mlr.framework.mybatis.core.util.JdbcUtils.getDbType();
            String condition = type == com.baomidou.mybatisplus.annotation.DbType.POSTGRE_SQL
                    ? "string_to_array(CAST(extra AS jsonb)->>'targetType', ',') @> ARRAY[{0}]::text[]"
                    : "FIND_IN_SET({0}, JSON_UNQUOTE(JSON_EXTRACT(extra, '$.targetType'))) > 0";
            query.apply(condition, req.getTargetType());
        }
        return selectPage(req, query);
    }

    /** PostgreSQL 用子查询限制批量更新。租户空值继承平台，零永久保留，暂停入库不改变既有记录期限。 */
    @Update("""
            UPDATE iot_video_alarm SET deleted = 1, update_time = CURRENT_TIMESTAMP, updater = '0'
            WHERE deleted = 0 AND id IN (
              SELECT a.id FROM iot_video_alarm a
              LEFT JOIN iot_video_alarm_config t ON t.scope_id = a.tenant_id AND t.deleted = 0
              LEFT JOIN iot_video_alarm_config p ON p.scope_id = 0 AND p.deleted = 0
              WHERE a.deleted = 0 AND a.tenant_id > 0
                AND COALESCE(t.keep_days, p.keep_days, #{defaultDays}) > 0
                AND a.alarm_time < (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Shanghai')
                    - COALESCE(t.keep_days, p.keep_days, #{defaultDays}) * INTERVAL '1 day'
              ORDER BY a.alarm_time, a.id LIMIT #{limit}
            )
            """)
    int deleteExpired(@Param("defaultDays") int defaultDays, @Param("limit") int limit);
}
