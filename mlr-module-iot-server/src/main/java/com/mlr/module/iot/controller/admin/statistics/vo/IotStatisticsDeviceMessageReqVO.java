package com.mlr.module.iot.controller.admin.statistics.vo;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.enums.DateIntervalEnum;
import com.mlr.framework.common.validation.InEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static com.mlr.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

@Schema(description = "管理后台 - IoT 设备消息数量统计 Response VO")
@Data
public class IotStatisticsDeviceMessageReqVO {

    @Schema(description = "时间间隔类型", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @InEnum(value = DateIntervalEnum.class, message = com.mlr.module.iot.constants.ErrorCodeConstants.IOT_STATISTICS_DEVICE_MESSAGE_REQ_VO_VALIDATION_MESSAGE)
    private Integer interval;

    @Schema(description = "时间范围", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    @Size(min = 2, max = 2, message = ErrorCodeConstants.IOT_DEVICE_MESSAGE_PAGE_REQ_VO_TIMES_MESSAGE)
    private LocalDateTime[] times;

}
