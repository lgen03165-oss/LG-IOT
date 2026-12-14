package com.mlr.module.iot.controller.admin.ota.vo.firmware;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - IoT OTA 固件更新 Request VO")
@Data
public class IotOtaFirmwareUpdateReqVO {

    @Schema(description = "固件编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = ErrorCodeConstants.IOT_OTA_FIRMWARE_UPDATE_REQ_VO_ID_MESSAGE)
    private Long id;

    @Schema(description = "固件名称", example = "智能开关固件")
    private String name;

    @Schema(description = "固件描述", example = "某品牌型号固件，测试用")
    private String description;

}
