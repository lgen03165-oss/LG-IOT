package com.mlr.module.iot.controller.admin.video.runtime.vo;

import jakarta.validation.constraints.*;

import lombok.Data;

import java.time.LocalDateTime;

/** 视频运行操作参数，租户和网关归属由服务端确定。 */
@Data
public class VideoRuntimeReqVO {
    @NotNull private Long channelId;
    /** 观看请求的码流档位，不修改通道永久配置。 */
    @NotBlank
    @Pattern(regexp = "DEFAULT|MAIN|SUB")
    private String streamProfile = "DEFAULT";
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private String command;

    @Min(0)
    @Max(255)
    private Integer speed = 100;

    /** 录像下载倍速，1 为原速，最大 16；仅下载使用。 */
    @Min(1)
    @Max(16)
    private Integer downloadSpeed;
    /** 持久下载的幂等请求号；启用任务模式后必填，由客户端为一次业务申请生成。 */
    @Size(max = 128)
    @Pattern(regexp = "[A-Za-z0-9_.:-]{1,128}")
    private String requestId;
}
