package com.mlr.module.iot.controller.admin.video.runtime.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

/** 前端控制请求：方向、变倍、聚焦光圈、预置位、巡航、扫描、辅助开关与雨刷共用一个入口。 */
@Data
public class VideoPtzReqVO {

    @Schema(description = "视频通道数据库主键")
    @NotNull
    private Long channelId;

    @Schema(
            description =
                    "控制动作：STOP、UP/DOWN/LEFT/RIGHT 及四个斜向、ZOOM_IN/ZOOM_OUT、"
                            + "FOCUS_NEAR/FOCUS_FAR、IRIS_IN/IRIS_OUT、PRESET_SET/PRESET_CALL/PRESET_DELETE、"
                            + "TOUR_POINT_ADD/TOUR_POINT_DELETE/TOUR_SPEED/TOUR_TIME/TOUR_START/TOUR_STOP、"
                            + "SCAN_START/SCAN_SET_LEFT/SCAN_SET_RIGHT/SCAN_SPEED/SCAN_STOP、"
                            + "AUX_ON/AUX_OFF、WIPER_ON/WIPER_OFF")
    @NotBlank
    private String command;

    @Schema(description = "速度，0~255，用于方向、变倍、聚焦与光圈")
    private Integer speed;

    @Schema(description = "预置位编号，1~255")
    private Integer presetId;

    @Schema(description = "巡航组号，0~255")
    private Integer tourId;

    @Schema(description = "扫描组号，0~255")
    private Integer scanId;

    @Schema(description = "辅助开关编号，1~255；雨刷固定为 1 号开关")
    private Integer auxId;

    @Schema(description = "巡航速度、停留时间或扫描速度，1~4095")
    private Integer value;
}
