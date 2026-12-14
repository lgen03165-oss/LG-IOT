package com.mlr.module.iot.api.video.dto;

import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 供仓储校验来源的原视频通道心跳超时记录。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class IotVideoOfflineEventRespDTO {

    private Long id;
    private Long channelId;
    private String deviceName;
    private String deviceCode;
    private Instant happenedAt;
}
