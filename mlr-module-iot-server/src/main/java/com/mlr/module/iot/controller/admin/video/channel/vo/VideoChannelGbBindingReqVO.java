package com.mlr.module.iot.controller.admin.video.channel.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/** 国标通道重新绑定，仅提交当前通道编号和目标国标设备及通道编码。 */
@Data
public class VideoChannelGbBindingReqVO {

    @NotNull
    @Positive
    private Long id;

    @NotBlank
    @Pattern(regexp = "[0-9]{20}")
    private String deviceCode;

    @NotBlank
    @Pattern(regexp = "[0-9]{20}")
    private String channelCode;
}
