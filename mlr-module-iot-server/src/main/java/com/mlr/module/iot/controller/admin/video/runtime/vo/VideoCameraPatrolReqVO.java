package com.mlr.module.iot.controller.admin.video.runtime.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import com.mlr.module.iot.service.video.camera.VideoCameraControls;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.web.bind.annotation.*;

/** 云台巡航配置请求。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VideoCameraPatrolReqVO {

    @NotNull
    @Positive
    private Long channelId;

    @NotNull
    private List<VideoCameraControls.Point> points;

}
