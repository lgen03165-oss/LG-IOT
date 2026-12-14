package com.mlr.module.iot.controller.admin.ota.vo.firmware;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.hibernate.validator.constraints.URL;

@Schema(description = "管理后台 - IoT OTA 固件创建 Request VO")
@Data
public class IotOtaFirmwareCreateReqVO {

    @Schema(description = "固件名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "智能开关固件")
    @NotEmpty(message = ErrorCodeConstants.IOT_OTA_FIRMWARE_CREATE_REQ_VO_NAME_MESSAGE)
    private String name;

    @Schema(description = "固件描述", example = "某品牌型号固件，测试用")
    private String description;

    @Schema(description = "版本号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1.0.0")
    @NotEmpty(message = ErrorCodeConstants.IOT_OTA_FIRMWARE_CREATE_REQ_VO_VERSION_MESSAGE)
    private String version;

    @Schema(description = "产品编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = ErrorCodeConstants.IOT_OTA_FIRMWARE_CREATE_REQ_VO_PRODUCT_ID_MESSAGE)
    private Long productId;

    @Schema(description = "固件文件 URL", requiredMode = Schema.RequiredMode.REQUIRED, example = "https://www.iocoder.cn/1.zip")
    @NotEmpty(message = ErrorCodeConstants.IOT_OTA_FIRMWARE_CREATE_REQ_VO_FILE_URL_MESSAGE)
    @URL(message = com.mlr.module.iot.constants.ErrorCodeConstants.IOT_OTA_FIRMWARE_CREATE_REQ_VO_VALIDATION_MESSAGE)
    private String fileUrl;

}
