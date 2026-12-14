package com.mlr.module.iot.controller.admin.video.alarm.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 仅返回当前层级的可编辑项，不暴露其他租户及操作人。 */
@Data
@Schema(description = "管理后台 - 视频告警配置")
public class VideoAlarmConfigRespVO {
    @Schema(description = "保存新告警")
    private Boolean enabled;
    @Schema(description = "允许现场抓图")
    private Boolean snapshotEnabled;
    @Schema(description = "保留天数，空继承平台，零长期保留")
    private Integer keepDays;
    @Schema(description = "当前修订号")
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
