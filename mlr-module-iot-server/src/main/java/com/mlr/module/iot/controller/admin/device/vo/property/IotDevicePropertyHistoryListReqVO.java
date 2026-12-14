package com.mlr.module.iot.controller.admin.device.vo.property;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static com.mlr.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

@Schema(description = "管理后台 - IoT 设备属性历史列表 Request VO")
@Data
public class IotDevicePropertyHistoryListReqVO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "177")
    @NotNull(message = ErrorCodeConstants.IOT_DEVICE_MESSAGE_PAGE_REQ_VO_DEVICE_ID_MESSAGE)
    private Long deviceId;

    @Schema(description = "属性标识符", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_PROPERTY_HISTORY_LIST_REQ_VO_IDENTIFIER_MESSAGE)
    private String identifier;

    @Schema(description = "时间范围", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    @Size(min = 2, max = 2, message = ErrorCodeConstants.IOT_DEVICE_MESSAGE_PAGE_REQ_VO_TIMES_MESSAGE)
    private LocalDateTime[] times;

}
