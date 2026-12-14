package com.mlr.module.iot.controller.admin.video.runtime.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** 预览申请的业务参数，服务端按通道核对设备码流能力。 */
@Data
public class VideoViewerAcquireReqVO {
    @NotNull private Long channelId;
    @NotBlank @Pattern(regexp = "DEFAULT|MAIN|SUB") private String streamProfile = "DEFAULT";
}
