package com.mlr.module.iot.controller.admin.device.vo.device;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.fesod.sheet.annotation.ExcelProperty;

/**
 * 设备导入记录，导入模板与读取操作共用列名。
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class IotDeviceImportExcelVO {

    @ExcelProperty("设备名称")
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_IMPORT_EXCEL_VO_DEVICE_NAME_MESSAGE)
    private String deviceName;

    @ExcelProperty("父设备名称")
    @Schema(description = "父设备名称", example = "网关001")
    private String parentDeviceName;

    @ExcelProperty("产品标识")
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_BY_PRODUCT_KEY_AND_NAMES_REQ_VO_PRODUCT_KEY_MESSAGE)
    private String productKey;

    @ExcelProperty("设备分组")
    private String groupNames;

}
