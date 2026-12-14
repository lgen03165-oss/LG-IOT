package com.mlr.module.iot.dal.dataobject.video.mediaserver;

import com.mlr.framework.mybatis.core.dataobject.BaseDO;
import com.mlr.framework.tenant.core.aop.TenantIgnore;
import com.mlr.framework.mybatis.core.type.EncryptTypeHandler;
import com.baomidou.mybatisplus.annotation.*;
import lombok.*;
import java.util.Map;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import java.time.LocalDateTime;
import java.math.BigDecimal;

/**
 * 媒体节点持久化对象。
 *
 * <p>媒体节点是平台共享基础设施（2026-09-20 用户裁定，与原 WVP 一致）：不带租户列，由平台管理员维护，
 * 租户隔离落在设备、通道、会话与播放凭据上。{@link TenantIgnore} 使租户拦截器跳过本表。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TenantIgnore
@TableName(value = "iot_video_media_server", autoResultMap = true)
@KeySequence("iot_video_media_server_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoMediaServerDO extends BaseDO {
    /** 媒体节点数据库主键。 */
    @TableId
    private Long id;
    /** ZLMediaKit节点标识，对应原媒体服务器字符串ID。 */
    private String nodeCode;
    /** 节点名称。 */
    private String name;
    /** 媒体实现类型，首期zlm。 */
    private String type;
    /** 媒体REST API主机。 */
    private String apiHost;
    /** 媒体REST API端口。 */
    private Integer apiPort;
    /** 客户端播放主机。 */
    private String streamHost;
    /** 媒体回调Hub主机。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String hookHost;
    /** SIP媒体协商地址。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String sdpHost;
    /** HTTP播放端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer httpPort;
    /** HTTPS播放端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer httpsPort;
    /** RTSP端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer rtspPort;
    /** RTSPS端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer rtspsPort;
    /** RTMP端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer rtmpPort;
    /** RTMPS端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer rtmpsPort;
    /** RTP代理端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer rtpPort;
    /** FLV播放端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer flvPort;
    /** HTTPS FLV端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer flvsPort;
    /** MP4点播端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer mp4Port;
    /** HTTPS MP4端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer mp4sPort;
    /** WebSocket FLV端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer wsFlvPort;
    /** 加密WebSocket FLV端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer wssFlvPort;
    /** WebRTC 信令端口，一般与 HTTP 端口相同。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer rtcPort;
    /** WebRTC 加密信令端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer rtcsPort;
    /** 是否启用RTP。 */
    private Boolean rtpEnabled;
    /** 接收RTP端口范围，起始端口-结束端口。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String rtpPortRange;
    /** 发送RTP端口范围。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String sendRtpPortRange;
    /** 媒体API密钥密文，使用EncryptTypeHandler。 */
    @ToString.Exclude
    @TableField(typeHandler = EncryptTypeHandler.class, updateStrategy = FieldStrategy.NOT_EMPTY)
    private String secret;
    /** 媒体节点侧录像目录。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String recordPath;
    /** 录像保留天数。 */
    private Integer recordDays;
    /** 录像助手服务端口，空或 0 表示未部署。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer recordAssistPort;
    /** 转码流名后缀，空表示该节点不提供转码流。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String transcodeSuffix;
    /** 是否允许 Hub 自动写入该节点的回调与 RTP 配置。 */
    private Boolean autoConfig;
    /** 是否默认节点，设备未指定节点时优先选它。 */
    private Boolean defaultNode;
    /** 媒体回调心跳间隔，秒。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer hookAliveInterval;
    /** 运行态节点在线状态，只读。 */
    private Boolean online;
    /** 运行态最后心跳时间，只读。 */
    private LocalDateTime lastHeartbeatTime;
    /** 管理配置是否启用。 */
    private Boolean enabled;
    /** 逐字段保留的来源元数据。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    @ToString.Exclude
    private Map<String, Object> extra;
}
