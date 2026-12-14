package com.mlr.module.iot.controller.admin.video.device.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import com.mlr.module.iot.controller.admin.video.device.vo.*;
import org.springframework.web.bind.annotation.*;

/** 设备接入配置提示。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VideoDeviceAccessRespVO {

    private boolean enabled;

    private String platformCode;

    private String realm;

    private String address;

    private Integer port;

}
