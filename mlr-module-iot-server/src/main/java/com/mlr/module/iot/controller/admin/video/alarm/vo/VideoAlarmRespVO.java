package com.mlr.module.iot.controller.admin.video.alarm.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/** 视频告警响应。 */
@Data
public class VideoAlarmRespVO {

    @Schema(description = "告警记录主键")
    private Long id;

    @Schema(description = "视频设备主键")
    private Long deviceId;

    @Schema(description = "视频通道主键")
    private Long channelId;

    @Schema(description = "上报报文中的设备编码")
    private String sourceDeviceCode;

    @Schema(description = "上报报文中的通道编码")
    private String sourceChannelCode;

    @Schema(description = "告警级别，1一级警情至4四级")
    private Integer alarmPriority;

    @Schema(description = "告警方式，1电话2设备3短信4GPS5视频6设备故障7其他")
    private Integer alarmMethod;

    @Schema(description = "告警类型编码")
    private String alarmType;

    @Schema(description = "告警类型扩展参数")
    private String alarmTypeParam;

    @Schema(description = "告警发生时间")
    private LocalDateTime alarmTime;

    @Schema(description = "告警描述")
    private String alarmDescription;

    @Schema(description = "告警点经度")
    private BigDecimal longitude;

    @Schema(description = "告警点纬度")
    private BigDecimal latitude;

    @Schema(description = "告警来源DEVICE设备上报、PLATFORM上级平台、MEDIA媒体事件")
    private String source;

    @Schema(description = "是否已处置")
    private Boolean handled;

    @Schema(description = "处置时间")
    private LocalDateTime handleTime;

    @Schema(description = "处置人")
    private String handler;

    @Schema(description = "处置说明")
    private String handleRemark;

    @Schema(description = "上报报文原字段")
    private Map<String, Object> extra;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "报警快照访问地址，只读")
    private String snapshotUrl;

    @Schema(description = "来源明确上报的识别对象PERSON或VEHICLE；未知不按告警描述猜测")
    public String getTargetType() {
        Object type = extra == null ? null : extra.get("targetType");
        return "PERSON".equals(type) || "VEHICLE".equals(type) ? (String) type : null;
    }
    @Schema(description = "设备明确上报的识别对象，可同时包含PERSON、VEHICLE")
    public java.util.List<String> getTargetTypes() {
        Object type = extra == null ? null : extra.get("targetType");
        if (!(type instanceof String text)) return java.util.List.of();
        return java.util.Arrays.stream(text.split(",")).filter(value -> "PERSON".equals(value) || "VEHICLE".equals(value)).distinct().toList();
    }
    @Schema(description = "现场抓图状态；历史记录没有状态时为空")
    public String getSnapshotStatus() { return snapshotText("status"); }

    @Schema(description = "服务端接收时间，毫秒时间戳")
    public Long getSnapshotReceivedAt() { return snapshotNumber("receivedAt"); }

    @Schema(description = "服务端收到抓图结果的时间，毫秒时间戳，并非图像帧时间")
    public Long getSnapshotCapturedAt() { return snapshotNumber("capturedAt"); }

    @Schema(description = "接收到抓图结果的延迟，毫秒")
    public Long getSnapshotDelayMs() { return snapshotNumber("delayMs"); }

    @Schema(description = "现场抓图未完成原因")
    public String getSnapshotReason() { return snapshotText("reason"); }

    private Object snapshotValue(String key) {
        if (extra == null || !(extra.get("snapshot") instanceof Map<?, ?> metadata)) return null;
        return metadata.get(key);
    }

    private String snapshotText(String key) {
        Object value = snapshotValue(key);
        return value instanceof String text ? text : null;
    }

    private Long snapshotNumber(String key) {
        Object value = snapshotValue(key);
        return value instanceof Number number ? number.longValue() : null;
    }
}
