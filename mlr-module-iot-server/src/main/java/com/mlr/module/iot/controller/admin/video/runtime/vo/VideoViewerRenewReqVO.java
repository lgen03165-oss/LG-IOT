package com.mlr.module.iot.controller.admin.video.runtime.vo;

import jakarta.validation.constraints.*;
import lombok.Data;
import java.util.List;

/** 批量续约，限制请求规模并逐项检查归属。 */
@Data
public class VideoViewerRenewReqVO {
    @NotEmpty @Size(max = 64)
    private List<@NotBlank @Size(max = 160) String> leaseIds;
}
