package com.mlr.module.iot.controller.admin.video.alarm.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 修改一个层级，租户编号由登录上下文确定。 */
@Data
@Schema(description = "管理后台 - 视频告警配置修改")
public class VideoAlarmConfigSaveReqVO {
    @NotNull
    @Schema(description = "是否保存新告警")
    private Boolean enabled;
    @NotNull
    @Schema(description = "允许现场抓图")
    private Boolean snapshotEnabled;
    @Min(0) @Max(36500)
    @Schema(description = "记录保留天数，零为长期，租户留空继承平台")
    private Integer keepDays;
    @NotNull @Min(0)
    @Schema(description = "读取时的修订号")
    private Long revision;
    /** 无实时流且没有直连抓图时自动拉流 */
    private Boolean pullOnAlarm;
    /** 自动补录告警后视频 */
    private Boolean alarmRecording;
    @Min(0) @Max(300)
    /** 回放前置秒数 */
    private Integer beforeSeconds;
    @Min(1) @Max(300)
    /** 回放后置秒数和告警补录时长 */
    private Integer afterSeconds;
    @jakarta.validation.constraints.Pattern(regexp = "CLOUD_FIRST|DEVICE_FIRST")
    /** 回放来源优先级 */
    private String sourcePriority;
}
