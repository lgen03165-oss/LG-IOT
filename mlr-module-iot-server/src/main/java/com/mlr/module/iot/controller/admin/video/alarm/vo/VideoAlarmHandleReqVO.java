package com.mlr.module.iot.controller.admin.video.alarm.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

/** 视频告警处理请求。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VideoAlarmHandleReqVO {

    @NotNull
    private Long id;

    @Size(max = 512)
    private String remark;

}
