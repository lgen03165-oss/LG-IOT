package com.mlr.module.iot.controller.admin.video.record.vo;
import com.mlr.framework.common.pojo.PageParam;
import lombok.Data;
/** 视频云录像索引分页条件。 */
@Data
public class VideoRecordPageReqVO extends PageParam {
    /** 视频通道数据库主键。 */
    private Long channelId;
    /** 媒体节点数据库主键。 */
    private Long mediaServerId;
    @org.springframework.format.annotation.DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    /** 录像开始时间；分页条件为起止时间数组。 */
    private java.time.LocalDateTime[] startTime;
}
