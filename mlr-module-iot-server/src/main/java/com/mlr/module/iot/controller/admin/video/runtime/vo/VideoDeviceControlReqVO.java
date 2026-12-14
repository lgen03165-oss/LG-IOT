package com.mlr.module.iot.controller.admin.video.runtime.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.util.Map;

/** 设备控制请求：重启、录像控制、布防撤防、报警复位、强制关键帧、看守位与拉框放大缩小。 */
@Data
public class VideoDeviceControlReqVO {

    @Schema(description = "视频设备数据库主键")
    @NotNull
    private Long deviceId;

    @Schema(description = "视频通道数据库主键；设备级控制（如重启）可不填")
    private Long channelId;

    @Schema(
            description =
                    "控制类型：TELEBOOT 重启、RECORD 录像控制、GUARD 布防撤防、ALARM_RESET 报警复位、"
                            + "IFRAME 强制关键帧、HOME_POSITION 看守位、DRAG_ZOOM_IN 拉框放大、DRAG_ZOOM_OUT 拉框缩小")
    @NotBlank
    private String controlType;

    @Schema(
            description =
                    "控制参数：RECORD 用 action=START|STOP；GUARD 用 action=SET|RESET；"
                            + "ALARM_RESET 用 alarmMethod、alarmType；HOME_POSITION 用 enabled、resetTime、presetIndex；"
                            + "拉框用 length、width、midPointX、midPointY、lengthX、lengthY")
    private Map<String, String> params;
}
