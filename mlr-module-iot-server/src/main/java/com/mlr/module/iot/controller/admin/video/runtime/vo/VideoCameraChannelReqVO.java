package com.mlr.module.iot.controller.admin.video.runtime.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

/** 云台控制的目标视频通道。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VideoCameraChannelReqVO {

    @NotNull
    @Positive
    private Long channelId;

}
