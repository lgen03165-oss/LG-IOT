package com.mlr.module.iot.controller.admin.video.alarm.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 同一次读取两层配置，便于展示当前租户的生效范围。 */
@Data
@Schema(description = "管理后台 - 视频告警两级设置")
public class VideoAlarmSettingsRespVO {
    @Schema(description = "平台总开关与默认值")
    private VideoAlarmConfigRespVO platform;
    @Schema(description = "当前租户开关与保留期")
    private VideoAlarmConfigRespVO tenant;
    @Schema(description = "当前身份是否可修改平台层级")
    private Boolean platformEditable;
}
