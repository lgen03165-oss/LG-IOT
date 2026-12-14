package com.mlr.module.iot.controller.admin.device.vo.device;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.Set;

@Schema(description = "管理后台 - IoT 设备解绑网关 Request VO")
@Data
public class IotDeviceUnbindGatewayReqVO {

    @Schema(description = "子设备编号列表", requiredMode = Schema.RequiredMode.REQUIRED, example = "1,2,3")
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_BIND_GATEWAY_REQ_VO_SUB_IDS_MESSAGE)
    private Set<Long> subIds;

    @Schema(description = "网关设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = ErrorCodeConstants.IOT_DEVICE_BIND_GATEWAY_REQ_VO_GATEWAY_ID_MESSAGE)
    private Long gatewayId;

}
