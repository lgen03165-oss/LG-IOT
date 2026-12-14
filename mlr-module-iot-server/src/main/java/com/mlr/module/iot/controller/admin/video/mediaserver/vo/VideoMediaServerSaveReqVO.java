package com.mlr.module.iot.controller.admin.video.mediaserver.vo;

import lombok.*;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.math.BigDecimal;

/** 媒体节点保存请求，仅允许配置字段。 */
@Data
public class VideoMediaServerSaveReqVO {
    @Schema(description = "媒体节点数据库主键")
    private Long id;
    @Schema(description = "ZLMediaKit节点标识，对应原媒体服务器字符串ID")
    @NotBlank
    @Size(max = 64)
    private String nodeCode;
    @Schema(description = "节点名称")
    @NotBlank
    @Size(max = 255)
    private String name;
    @Schema(description = "媒体实现类型，首期zlm")
    @Size(max = 16)
    @NotNull
    private String type = "zlm";
    @Schema(description = "媒体REST API主机")
    @NotBlank
    @Size(max = 255)
    private String apiHost;
    @Schema(description = "媒体REST API端口")
    @NotNull
    @Min(1)
    @Max(65535)
    private Integer apiPort = 80;
    @Schema(description = "客户端播放主机")
    @NotBlank
    @Size(max = 255)
    private String streamHost;
    @Schema(description = "媒体回调Hub主机")
    @Size(max = 255)
    private String hookHost;
    @Schema(description = "SIP媒体协商地址")
    @Size(max = 255)
    private String sdpHost;
    @Schema(description = "HTTP播放端口")
    @Min(1)
    @Max(65535)
    private Integer httpPort;
    @Schema(description = "HTTPS播放端口")
    @Min(1)
    @Max(65535)
    private Integer httpsPort;
    @Schema(description = "RTSP端口")
    @Min(1)
    @Max(65535)
    private Integer rtspPort;
    @Schema(description = "RTSPS端口")
    @Min(1)
    @Max(65535)
    private Integer rtspsPort;
    @Schema(description = "RTMP端口")
    @Min(1)
    @Max(65535)
    private Integer rtmpPort;
    @Schema(description = "RTMPS端口")
    @Min(1)
    @Max(65535)
    private Integer rtmpsPort;
    @Schema(description = "RTP代理端口")
    @Min(1)
    @Max(65535)
    private Integer rtpPort;
    @Schema(description = "FLV播放端口")
    @Min(1)
    @Max(65535)
    private Integer flvPort;
    @Schema(description = "HTTPS FLV端口")
    @Min(1)
    @Max(65535)
    private Integer flvsPort;
    @Schema(description = "MP4点播端口")
    @Min(1)
    @Max(65535)
    private Integer mp4Port;
    @Schema(description = "HTTPS MP4端口")
    @Min(1)
    @Max(65535)
    private Integer mp4sPort;
    @Schema(description = "WebSocket FLV端口")
    @Min(1)
    @Max(65535)
    private Integer wsFlvPort;
    @Schema(description = "加密WebSocket FLV端口")
    @Min(1)
    @Max(65535)
    private Integer wssFlvPort;
    @Schema(description = "WebRTC信令端口，一般与HTTP端口相同")
    @Min(1)
    @Max(65535)
    private Integer rtcPort;
    @Schema(description = "WebRTC加密信令端口")
    @Min(1)
    @Max(65535)
    private Integer rtcsPort;
    @Schema(description = "是否启用RTP")
    @NotNull
    private Boolean rtpEnabled = true;
    @Schema(description = "接收RTP端口范围，起始端口-结束端口")
    @Size(max = 32)
    private String rtpPortRange;
    @Schema(description = "发送RTP端口范围")
    @Size(max = 32)
    private String sendRtpPortRange;
    @Schema(description = "新媒体密钥，留空保留原值，服务端加密")
    @Size(max = 200)
    @ToString.Exclude
    private String secret;
    @Schema(description = "媒体节点侧录像目录")
    @Size(max = 1024)
    private String recordPath;
    @Schema(description = "录像保留天数")
    @NotNull
    @Min(0)
    private Integer recordDays = 7;
    @Schema(description = "录像助手服务端口，未部署可不填")
    @Min(1)
    @Max(65535)
    private Integer recordAssistPort;
    @Schema(description = "转码流名后缀，留空表示该节点不提供转码流")
    @Size(max = 32)
    private String transcodeSuffix;
    @Schema(description = "是否允许平台自动写入该节点的回调与RTP配置")
    @NotNull
    private Boolean autoConfig = false;
    @Schema(description = "是否默认节点，设备未指定节点时优先选它")
    @NotNull
    private Boolean defaultNode = false;
    @Schema(description = "媒体回调心跳间隔，秒")
    @Min(1)
    private Integer hookAliveInterval;
    @Schema(description = "管理配置是否启用")
    @NotNull
    private Boolean enabled = true;
}
