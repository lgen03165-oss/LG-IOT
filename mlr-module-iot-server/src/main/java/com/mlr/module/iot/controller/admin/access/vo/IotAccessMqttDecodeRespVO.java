package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.Map;

/** 协议返回的属性与回执内容，不代表现场设备已执行指令。 */
@Data
public class IotAccessMqttDecodeRespVO {
    @Schema(description = "解析器版本")
    private String parserVersion;
    @Schema(description = "报文中的请求编号")
    private String requestId;
    @Schema(description = "对应的物模型方法")
    private String method;
    @Schema(description = "厂商应答码，主动上报为空")
    private Integer code;
    @Schema(description = "有效属性")
    private Map<String, Integer> properties;
}
