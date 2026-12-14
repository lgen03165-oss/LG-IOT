package com.mlr.module.iot.dal.mysql.video.runtime;

import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.dal.dataobject.video.runtime.VideoOfflineEventDO;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 原离线事件只追加，读操作以已核验的租户和通道限定结果。 */
@Mapper
public interface VideoOfflineEventMapper extends BaseMapperX<VideoOfflineEventDO> {

    /** 在视频设备行锁内归档本次实际转为离线的叶子视频通道。 */
    @Insert("""
            INSERT INTO iot_video_heartbeat_offline_event
                (tenant_id, device_id, channel_id, registration_id, device_name, device_code, happened_time)
            SELECT tenant_id, device_id, id, #{registrationId}, COALESCE(NULLIF(custom_name, ''), name),
                   source_channel_id, #{happenedTime}
            FROM iot_video_channel
            WHERE tenant_id = #{tenantId} AND device_id = #{deviceId} AND deleted = 0 AND online = TRUE
              AND source_type = 'GB28181' AND channel_type = 'CHANNEL' AND parental = FALSE
              AND (length(source_channel_id) <> 20 OR substr(source_channel_id, 11, 3) <> '137')
            FOR UPDATE
            ON CONFLICT (tenant_id, channel_id, registration_id) DO NOTHING
            """)
    void archive(@Param("tenantId") Long tenantId, @Param("deviceId") Long deviceId,
                 @Param("registrationId") String registrationId, @Param("happenedTime") LocalDateTime happenedTime);

    /** APP 最近事件按原发生时间倒序展示。 */
    default List<VideoOfflineEventDO> selectRecent(Long tenantId, Long channelId, Long deviceId) {
        return selectList(new LambdaQueryWrapperX<VideoOfflineEventDO>()
                .eq(VideoOfflineEventDO::getTenantId, tenantId)
                .eq(VideoOfflineEventDO::getChannelId, channelId)
                .eq(VideoOfflineEventDO::getDeviceId, deviceId)
                .orderByDesc(VideoOfflineEventDO::getHappenedTime, VideoOfflineEventDO::getId).last("LIMIT 20"));
    }

    /** 异常提交时必须按原主键和已核验通道重新读取。 */
    default VideoOfflineEventDO selectOriginal(Long tenantId, Long channelId, Long deviceId, Long eventId) {
        return selectOne(new LambdaQueryWrapperX<VideoOfflineEventDO>()
                .eq(VideoOfflineEventDO::getTenantId, tenantId)
                .eq(VideoOfflineEventDO::getChannelId, channelId)
                .eq(VideoOfflineEventDO::getDeviceId, deviceId)
                .eq(VideoOfflineEventDO::getId, eventId));
    }
}
