package com.mlr.module.iot.controller.admin.video.runtime.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

/** 移动端语音对讲发起请求。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VideoMobileTalkStartReqVO {

    @NotNull
    @Positive
    private Long channelId;

    @Pattern(regexp="[a-f0-9]{32}")
    private String requestId;

}
