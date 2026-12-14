package com.mlr.module.iot.controller.admin.video.runtime.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

/** 移动端语音对讲发布请求。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VideoMobileTalkPublishReqVO {

    @NotBlank
    @Pattern(regexp="[a-f0-9]{32}")
    private String sessionId;

    @NotBlank
    @Size(max=65536)
    private String sdp;

}
