package com.mlr.module.iot.api.video.evidence.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 影像证据探查请求：一次可问多路摄像头
 */
@Data
public class VideoEvidenceProbeReqDTO {

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {
        /** 国标设备号（视频平台设备的 gbDeviceId） */
        private String deviceCode;
        /** 国标通道号（设备上报的通道编码） */
        private String channelCode;
        /** 取录像开始时间 */
        private LocalDateTime startTime;
        /** 取录像结束时间 */
        private LocalDateTime endTime;
    }

}
