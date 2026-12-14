package com.mlr.module.iot.controller.admin.video.record.vo;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;
/** 视频云录像索引响应，不暴露租户内部信息或媒体文件系统路径。 */
@Data
public class VideoRecordRespVO {
    /** 记录主键。 */
    private Long id;
    /** 视频通道数据库主键。 */
    private Long channelId;
    /** 媒体节点数据库主键。 */
    private Long mediaServerId;
    /** 媒体应用名。 */
    private String app;
    /** 媒体流标识。 */
    private String stream;
    /** SIP会话标识。 */
    private String callId;
    /** 录像开始时间；分页条件为起止时间数组。 */
    private LocalDateTime startTime;
    /** 录像结束时间。 */
    private LocalDateTime endTime;
    /** 录像时长，毫秒。 */
    private Long durationMs;
    /** 录像文件名。 */
    private String fileName;
    /** 文件大小，字节。 */
    private Long fileSize;
    /** 是否收藏保护。 */
    private Boolean collected;
    /** 创建时间。 */
    private LocalDateTime createTime;
}
