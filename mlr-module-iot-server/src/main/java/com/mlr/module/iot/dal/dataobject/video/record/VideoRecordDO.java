package com.mlr.module.iot.dal.dataobject.video.record;

import com.mlr.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.time.LocalDateTime;
import java.util.Map;

/** 视频云录像索引，归属当前租户。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_record", autoResultMap = true)
@KeySequence("iot_video_record_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoRecordDO extends TenantBaseDO {
    /** 录像索引主键。 */
    @TableId
    private Long id;
    /** 同租户视频通道主键。 */
    private Long channelId;
    /** 同租户媒体节点主键。 */
    private Long mediaServerId;
    /** 媒体应用名。 */
    private String app;
    /** 媒体流标识。 */
    private String stream;
    /** SIP会话标识。 */
    private String callId;
    /** 录像开始时间，毫秒精度，按平台配置时区转换。 */
    private LocalDateTime startTime;
    /** 录像结束时间，毫秒精度。 */
    private LocalDateTime endTime;
    /** 录像持续时长，毫秒。 */
    private Long durationMs;
    /** 录像文件名。 */
    private String fileName;
    /** 媒体节点侧文件路径，非客户端播放URL。 */
    private String filePath;
    /** 文件大小，字节。 */
    private Long fileSize;
    /** 是否收藏保护。 */
    private Boolean collected;
    /** 逐字段保留的来源元数据。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> extra;
}
