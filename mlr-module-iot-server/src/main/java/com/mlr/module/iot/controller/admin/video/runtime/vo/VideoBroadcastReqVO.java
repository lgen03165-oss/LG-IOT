package com.mlr.module.iot.controller.admin.video.runtime.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotNull;

import lombok.Data;

/** 语音广播请求：把一路已在推流的音频喊到指定通道的设备上。 */
@Data
public class VideoBroadcastReqVO {

    @Schema(description = "要喊话的通道主键")
    @NotNull
    private Long channelId;

    @Schema(description = "音频来源推流主键，须为本租户已登记且正在推流的来源")
    @NotNull
    private Long pushId;
}
