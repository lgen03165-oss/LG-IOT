package com.mlr.module.iot.dal.dataobject.video.source;

import com.mlr.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;

import lombok.*;

import java.util.Map;

/**
 * 拉流代理来源。
 *
 * <p>由媒体节点主动去源地址取流。按需拉流开启时，有人观看才拉、无人观看即停，平时不占源端带宽。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_stream_proxy", autoResultMap = true)
@KeySequence("iot_video_stream_proxy_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoStreamProxyDO extends TenantBaseDO {
    /** 拉流代理主键。 */
    @TableId
    private Long id;
    /** 拉流代理名称。 */
    private String name;
    /** 媒体应用名。 */
    private String app;
    /** 媒体流标识。 */
    private String stream;
    /** 拉流源地址，支持 rtsp、rtmp、http 等。 */
    private String srcUrl;
    /** 拉流方式：default 用媒体服务内置拉流，ffmpeg 用外部转码命令。 */
    private String proxyType;
    /** ffmpeg 方式使用的媒体服务命令模板键。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String ffmpegCmdKey;
    /** rtsp 拉流传输方式 tcp 或 udp。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String rtspType;
    /** 拉流超时时间，毫秒。 */
    private Integer timeoutMs;
    /** 是否保留音频。 */
    private Boolean enableAudio;
    /** 是否自动录制 MP4。 */
    private Boolean enableMp4;
    /** 是否按需拉流：有人观看才拉、无人观看即停。 */
    private Boolean pullOnDemand;
    /** 指定平台共享媒体节点；为空表示按策略选择。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long mediaServerId;
    /** 是否启用该代理。 */
    private Boolean enabled;
    /** 运行态是否正在拉流，只读。 */
    private Boolean pulling;
    /** 运行态实际承载该流的媒体节点，只读。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long runningMediaServerId;
    /** 逐字段保留的来源元数据。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    @ToString.Exclude
    private Map<String, Object> extra;
}
