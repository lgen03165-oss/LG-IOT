package com.mlr.module.iot.controller.admin.video.position.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 移动位置轨迹响应。 */
@Data
public class VideoMobilePositionRespVO {

    @Schema(description = "位置记录主键")
    private Long id;

    @Schema(description = "视频设备主键")
    private Long deviceId;

    @Schema(description = "视频通道主键")
    private Long channelId;

    @Schema(description = "上报报文中的通道编码")
    private String sourceChannelCode;

    @Schema(description = "定位时间")
    private LocalDateTime reportTime;

    @Schema(description = "经度，度")
    private BigDecimal longitude;

    @Schema(description = "纬度，度")
    private BigDecimal latitude;

    @Schema(description = "海拔高度，米")
    private BigDecimal altitude;

    @Schema(description = "速度，公里每小时")
    private BigDecimal speed;

    @Schema(description = "方向角，度")
    private BigDecimal direction;

    @Schema(description = "坐标系")
    private String geoCoordSys;

    @Schema(description = "数据来源NOTIFY订阅通知、QUERY主动查询")
    private String source;
}
