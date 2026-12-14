package com.mlr.module.iot.controller.admin.video.runtime.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.LinkedHashMap;
import java.util.Map;

/** 设备历史报警查询：时间区间沿用通用运行参数，另加国标的级别与方式条件。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class VideoAlarmQueryReqVO extends VideoRuntimeReqVO {

    @Schema(description = "起始报警级别，0一级至4四级")
    @Min(0)
    @Max(4)
    private Integer startPriority;

    @Schema(description = "结束报警级别，0一级至4四级")
    @Min(0)
    @Max(4)
    private Integer endPriority;

    @Schema(description = "报警方式，0全部、1电话、2设备、3短信、4GPS、5视频、6设备故障、7其他")
    @Min(0)
    @Max(9)
    private Integer alarmMethod;

    /** 转成网关校验用的字符串参数；空值不下发，由网关按国标默认值处理。 */
    public Map<String, String> filters() {
        Map<String, String> values = new LinkedHashMap<>();
        if (startPriority != null) values.put("startPriority", String.valueOf(startPriority));
        if (endPriority != null) values.put("endPriority", String.valueOf(endPriority));
        if (alarmMethod != null) values.put("alarmMethod", String.valueOf(alarmMethod));
        return values;
    }
}
