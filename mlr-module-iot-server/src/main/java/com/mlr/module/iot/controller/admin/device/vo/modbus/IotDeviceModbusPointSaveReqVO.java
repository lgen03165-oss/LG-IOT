package com.mlr.module.iot.controller.admin.device.vo.modbus;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

@Schema(description = "管理后台 - IoT 设备 Modbus 点位配置新增/修改 Request VO")
@Data
public class IotDeviceModbusPointSaveReqVO {

    @Schema(description = "主键", example = "1")
    private Long id;

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = ErrorCodeConstants.IOT_DEVICE_MESSAGE_PAGE_REQ_VO_DEVICE_ID_MESSAGE)
    private Long deviceId;

    @Schema(description = "物模型属性编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "2048")
    @NotNull(message = ErrorCodeConstants.IOT_DEVICE_MODBUS_POINT_SAVE_REQ_VO_THING_MODEL_ID_MESSAGE)
    private Long thingModelId;

    @Schema(description = "Modbus 功能码", requiredMode = Schema.RequiredMode.REQUIRED, example = "3")
    @NotNull(message = ErrorCodeConstants.IOT_DEVICE_MODBUS_POINT_SAVE_REQ_VO_FUNCTION_CODE_MESSAGE)
    private Integer functionCode;

    @Schema(description = "寄存器起始地址", requiredMode = Schema.RequiredMode.REQUIRED, example = "0")
    @NotNull(message = ErrorCodeConstants.IOT_DEVICE_MODBUS_POINT_SAVE_REQ_VO_REGISTER_ADDRESS_MESSAGE)
    private Integer registerAddress;

    @Schema(description = "寄存器数量", example = "1")
    private Integer registerCount;

    @Schema(description = "字节序", requiredMode = Schema.RequiredMode.REQUIRED, example = "AB")
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_MODBUS_POINT_SAVE_REQ_VO_BYTE_ORDER_MESSAGE)
    private String byteOrder;

    @Schema(description = "原始数据类型", requiredMode = Schema.RequiredMode.REQUIRED, example = "INT16")
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_MODBUS_POINT_SAVE_REQ_VO_RAW_DATA_TYPE_MESSAGE)
    private String rawDataType;

    @Schema(description = "缩放因子", example = "1.0")
    private BigDecimal scale;

    @Schema(description = "轮询间隔（毫秒）", example = "5000")
    private Integer pollInterval;

    @Schema(description = "状态", requiredMode = Schema.RequiredMode.REQUIRED, example = "0")
    @NotNull(message = ErrorCodeConstants.IOT_DEVICE_MODBUS_CONFIG_SAVE_REQ_VO_STATUS_MESSAGE)
    private Integer status;

}
