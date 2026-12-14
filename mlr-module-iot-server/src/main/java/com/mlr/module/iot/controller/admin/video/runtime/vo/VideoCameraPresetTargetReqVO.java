package com.mlr.module.iot.controller.admin.video.runtime.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

/** 云台的目标预置点。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VideoCameraPresetTargetReqVO {

    @NotNull
    @Positive
    private Long channelId;

    @Min(1)
    @Max(300)
    private int id;

}
