package com.mlr.module.iot.dal.dataobject.video.runtime;

import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 视频通道由在线转为心跳超时后的不可变原始记录，归属和显示信息在落库时保存。 */
@Data
@TableName("iot_video_heartbeat_offline_event")
public class VideoOfflineEventDO {

    private Long id;
    private Long tenantId;
    private Long deviceId;
    private Long channelId;
    private String registrationId;
    private String deviceName;
    private String deviceCode;
    /** 原心跳截止时间，按 UTC 保存。 */
    private LocalDateTime happenedTime;
}
