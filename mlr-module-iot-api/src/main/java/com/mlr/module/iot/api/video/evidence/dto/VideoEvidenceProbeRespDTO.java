package com.mlr.module.iot.api.video.evidence.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 影像证据探查结果：只陈述事实，不下「有没有证据」的结论，结论由调用方按自己的口径下
 */
@Data
public class VideoEvidenceProbeRespDTO {

    private String deviceCode;
    private String channelCode;

    /** 视频平台里是否找到这路通道；false 时下面各项都没有意义 */
    private Boolean channelFound;
    /** 视频平台通道主键，回放接口 /iot/video/runtime/playback 要的 channelId */
    private Long channelId;
    private String channelName;
    /** 设备是否在线 */
    private Boolean deviceOnline;
    /** 通道是否在线 */
    private Boolean channelOnline;

    /** 与请求时间段有交集的普通录像索引，按开始时间升序；排除未核历史时间映射的下载切片，不代表文件授权已验收。 */
    private List<Segment> segments = new ArrayList<>();

    @Data
    public static class Segment {
        private Long recordId;
        private LocalDateTime startTime;
        private LocalDateTime endTime;
    }

}
