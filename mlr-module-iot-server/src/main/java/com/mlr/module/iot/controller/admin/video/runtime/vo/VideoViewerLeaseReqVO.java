package com.mlr.module.iot.controller.admin.video.runtime.vo;

import jakarta.validation.constraints.*;
import lombok.Data;

/** 凭租约退出、刷新播放凭据或恢复观看，服务端核验租约归属。 */
@Data
public class VideoViewerLeaseReqVO {
    @NotBlank @Size(max = 160) private String leaseId;
}
