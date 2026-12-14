package com.mlr.module.iot.controller.admin.video.alarm.vo;

import com.mlr.module.iot.controller.admin.video.record.vo.VideoTimelineClipRespVO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 告警回放的设备时间窗与可见云录像索引，不下发内部媒体地址。 */
@Data
public class VideoAlarmPlaybackRespVO {
    private Long channelId;
    private LocalDateTime alarmTime;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private String sourcePriority;
    private List<VideoTimelineClipRespVO> records;
}
