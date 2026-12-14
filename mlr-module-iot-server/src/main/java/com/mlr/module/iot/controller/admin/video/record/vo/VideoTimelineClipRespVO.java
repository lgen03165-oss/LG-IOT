package com.mlr.module.iot.controller.admin.video.record.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 录像时间轴片段。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VideoTimelineClipRespVO {

    private Long id;

    private java.time.LocalDateTime startTime;

    private java.time.LocalDateTime endTime;

}
