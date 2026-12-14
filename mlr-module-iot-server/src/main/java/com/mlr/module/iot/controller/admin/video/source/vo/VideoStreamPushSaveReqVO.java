package com.mlr.module.iot.controller.admin.video.source.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.*;

import lombok.Data;
import lombok.ToString;

/** 推流来源保存请求；推流状态由媒体回调维护，不可由页面写入。 */
@Data
public class VideoStreamPushSaveReqVO {

    @Schema(description = "推流来源主键")
    private Long id;

    @Schema(description = "推流来源名称")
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

    @Schema(description = "推流鉴权密钥，留空表示保留原值")
    @ToString.Exclude
    @Size(max = 64)
    private String pushKey;

    @Schema(description = "是否保留音频")
    private Boolean enableAudio;

    @Schema(description = "推流时是否自动录制MP4")
    private Boolean enableMp4;
}
