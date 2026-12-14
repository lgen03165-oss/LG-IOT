package com.mlr.module.iot.controller.admin.video.alarm.vo;

import com.mlr.framework.common.pojo.PageParam;

import lombok.Data;

import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

/** 视频告警分页条件。 */
@Data
public class VideoAlarmPageReqVO extends PageParam {

    /** 视频设备主键。 */
    private Long deviceId;
    /** 视频通道主键。 */
    private Long channelId;
    /** 设备明确识别的目标类型；不传时读取全部消息。 */
    @jakarta.validation.constraints.Pattern(regexp = "PERSON|VEHICLE")
    private String targetType;
    /** 告警级别 1~4。 */
    private Integer alarmPriority;
    /** 告警方式 1~7。 */
    private Integer alarmMethod;
    /** 是否已处置。 */
    private Boolean handled;
    /** 告警时间范围，起止两个元素。 */
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime[] alarmTime;
}
