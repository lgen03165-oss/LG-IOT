package com.mlr.module.iot.core.biz.dto;
import lombok.Data;
import lombok.ToString;
/** HTTP相机识别图片，仅接收图片内容。 */
@Data
public class IotCameraImageUploadReqDTO {
    private Long deviceId;
    private Long tenantId;
    private String externalId;
    @ToString.Exclude
    private byte[] fullImage;
    @ToString.Exclude
    private byte[] plateImage;
}
