package com.mlr.module.iot.controller.admin.video.mediaserver.vo;

import lombok.*;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.framework.common.util.object.BeanUtils;

/** 媒体节点响应，密钥不回显。 */
@Data
public class VideoMediaServerRespVO {
    @Schema(description = "媒体节点数据库主键")
    private Long id;
    @Schema(description = "ZLMediaKit节点标识，对应原媒体服务器字符串ID")
    private String nodeCode;
    @Schema(description = "节点名称")
    private String name;
    @Schema(description = "媒体实现类型，首期zlm")
    private String type;
    @Schema(description = "媒体REST API主机")
    private String apiHost;
    @Schema(description = "媒体REST API端口")
    private Integer apiPort;
    @Schema(description = "客户端播放主机")
    private String streamHost;
    @Schema(description = "媒体回调Hub主机")
    private String hookHost;
    @Schema(description = "SIP媒体协商地址")
    private String sdpHost;
    @Schema(description = "HTTP播放端口")
    private Integer httpPort;
    @Schema(description = "HTTPS播放端口")
    private Integer httpsPort;
    @Schema(description = "RTSP端口")
    private Integer rtspPort;
    @Schema(description = "RTSPS端口")
    private Integer rtspsPort;
    @Schema(description = "RTMP端口")
    private Integer rtmpPort;
    @Schema(description = "RTMPS端口")
    private Integer rtmpsPort;
    @Schema(description = "RTP代理端口")
    private Integer rtpPort;
    @Schema(description = "FLV播放端口")
    private Integer flvPort;
    @Schema(description = "HTTPS FLV端口")
    private Integer flvsPort;
    @Schema(description = "MP4点播端口")
    private Integer mp4Port;
    @Schema(description = "HTTPS MP4端口")
    private Integer mp4sPort;
    @Schema(description = "WebSocket FLV端口")
    private Integer wsFlvPort;
    @Schema(description = "加密WebSocket FLV端口")
    private Integer wssFlvPort;
    @Schema(description = "WebRTC信令端口")
    private Integer rtcPort;
    @Schema(description = "WebRTC加密信令端口")
    private Integer rtcsPort;
    @Schema(description = "是否启用RTP")
    private Boolean rtpEnabled;
    @Schema(description = "接收RTP端口范围，起始端口-结束端口")
    private String rtpPortRange;
    @Schema(description = "发送RTP端口范围")
    private String sendRtpPortRange;
    @Schema(description = "媒体节点侧录像目录")
    private String recordPath;
    @Schema(description = "录像保留天数")
    private Integer recordDays;
    @Schema(description = "录像助手服务端口")
    private Integer recordAssistPort;
    @Schema(description = "转码流名后缀")
    private String transcodeSuffix;
    @Schema(description = "是否允许平台自动写入该节点配置")
    private Boolean autoConfig;
    @Schema(description = "是否默认节点")
    private Boolean defaultNode;
    @Schema(description = "媒体回调心跳间隔，秒")
    private Integer hookAliveInterval;
    @Schema(description = "运行态节点在线状态，只读")
    private Boolean online;
    @Schema(description = "运行态最后心跳时间，只读")
    private LocalDateTime lastHeartbeatTime;
    @Schema(description = "管理配置是否启用")
    private Boolean enabled;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
    @Schema(description = "是否已配置媒体密钥")
    private Boolean hasSecret;
    /** 将持久化对象转换为不含密钥的接口对象。 */
    public static VideoMediaServerRespVO from(VideoMediaServerDO value) {
        VideoMediaServerRespVO result = BeanUtils.toBean(value, VideoMediaServerRespVO.class);
        result.setHasSecret(value.getSecret() != null && !value.getSecret().isEmpty());
        return result;
    }
}
