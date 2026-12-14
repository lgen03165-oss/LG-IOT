package com.mlr.module.iot.controller.admin.video.position.vo;

import com.mlr.framework.common.pojo.PageParam;

import lombok.Data;

import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

/** 移动位置轨迹分页条件。 */
@Data
public class VideoMobilePositionPageReqVO extends PageParam {

    /** 视频设备主键。 */
    private Long deviceId;
    /** 视频通道主键。 */
    private Long channelId;
    /** 定位时间范围，起止两个元素。 */
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime[] reportTime;
}
