package com.mlr.module.iot.controller.admin.video.source.vo;

import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamProxyDO;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

import java.time.LocalDateTime;

/** 拉流代理响应。 */
@Data
public class VideoStreamProxyRespVO {
    @Schema(description = "拉流代理主键")
    private Long id;
    @Schema(description = "拉流代理名称")
    private String name;
    @Schema(description = "媒体应用名")
    private String app;
    @Schema(description = "媒体流标识")
    private String stream;
    @Schema(description = "拉流源地址")
    private String srcUrl;
    @Schema(description = "拉流方式，default或ffmpeg")
    private String proxyType;
    @Schema(description = "ffmpeg方式使用的媒体服务命令模板键")
    private String ffmpegCmdKey;
    @Schema(description = "rtsp拉流传输方式")
    private String rtspType;
    @Schema(description = "拉流超时时间，毫秒")
    private Integer timeoutMs;
    @Schema(description = "是否保留音频")
    private Boolean enableAudio;
    @Schema(description = "是否自动录制MP4")
    private Boolean enableMp4;
    @Schema(description = "是否按需拉流")
    private Boolean pullOnDemand;
    @Schema(description = "指定媒体节点")
    private Long mediaServerId;
    @Schema(description = "是否启用")
    private Boolean enabled;
    @Schema(description = "运行态是否正在拉流，只读")
    private Boolean pulling;
    @Schema(description = "运行态实际承载该流的媒体节点，只读")
    private Long runningMediaServerId;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "更新时间")
    private LocalDateTime updateTime;

    public static VideoStreamProxyRespVO from(VideoStreamProxyDO value) {
        return BeanUtils.toBean(value, VideoStreamProxyRespVO.class);
    }
}
