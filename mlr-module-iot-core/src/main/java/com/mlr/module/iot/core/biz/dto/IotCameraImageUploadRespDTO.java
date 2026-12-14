package com.mlr.module.iot.core.biz.dto;
import lombok.Data;
/** HTTP相机识别图片保存结果。 */
@Data
public class IotCameraImageUploadRespDTO {
    private String fullImageUrl;
    private String plateImageUrl;
}
