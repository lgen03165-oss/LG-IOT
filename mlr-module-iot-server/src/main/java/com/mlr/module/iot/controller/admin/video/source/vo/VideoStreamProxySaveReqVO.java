package com.mlr.module.iot.controller.admin.video.source.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.*;

import lombok.Data;

/** 拉流代理保存请求；拉流状态由媒体回调维护，不可由页面写入。 */
@Data
public class VideoStreamProxySaveReqVO {

    @Schema(description = "拉流代理主键")
    private Long id;

    @Schema(description = "拉流代理名称")
    @NotBlank
    @Size(max = 255)
    private String name;

    @Schema(description = "媒体应用名")
    @NotBlank
    @Pattern(regexp = "[A-Za-z0-9_-]{1,64}")
    private String app;

    @Schema(description = "媒体流标识")
    @NotBlank
    @Pattern(regexp = "[A-Za-z0-9_.-]{1,255}")
    private String stream;

    @Schema(description = "拉流源地址，支持rtsp、rtmp、http")
    @NotBlank
    @Size(max = 1024)
    private String srcUrl;

    @Schema(description = "拉流方式，default或ffmpeg")
    @Pattern(regexp = "default|ffmpeg")
    private String proxyType;

    @Schema(description = "ffmpeg方式使用的媒体服务命令模板键")
    @Size(max = 64)
    private String ffmpegCmdKey;

    @Schema(description = "rtsp拉流传输方式tcp或udp")
    @Pattern(regexp = "tcp|udp")
    private String rtspType;

    @Schema(description = "拉流超时时间，毫秒")
    @Min(1000)
    @Max(600000)
    private Integer timeoutMs;

    @Schema(description = "是否保留音频")
    private Boolean enableAudio;

    @Schema(description = "是否自动录制MP4")
    private Boolean enableMp4;

    @Schema(description = "是否按需拉流")
    private Boolean pullOnDemand;

    @Schema(description = "指定媒体节点，留空按策略选择")
    private Long mediaServerId;

    @Schema(description = "是否启用")
    private Boolean enabled;
}
