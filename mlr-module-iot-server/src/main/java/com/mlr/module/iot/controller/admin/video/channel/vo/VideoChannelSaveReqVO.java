package com.mlr.module.iot.controller.admin.video.channel.vo;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import lombok.*;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.math.BigDecimal;

/** 视频通道保存请求，仅允许配置字段。 */
@Data
public class VideoChannelSaveReqVO {
    @Schema(description = "视频通道数据库主键")
    private Long id;
    @Schema(description = "通道来源：GB28181国标设备、PUSH外部推流、PROXY拉流代理")
    @Pattern(regexp = "GB28181|PUSH|PROXY")
    private String sourceType;
    @Schema(description = "所属视频父设备数据库主键；国标来源必填，其他来源必须为空")
    @Positive
    private Long deviceId;
    @Schema(description = "非国标来源的来源记录主键，按来源类型解释；国标来源必须为空")
    @Positive
    private Long sourceId;
    @Schema(description = "设备目录原始通道国标号，对应原wvp_device_channel.device_id")
    @NotBlank
    @Pattern(regexp = "[0-9]{20}", message = ErrorCodeConstants.VIDEO_CHANNEL_SAVE_REQ_VO_SOURCE_CHANNEL_ID_MESSAGE)
    private String sourceChannelId;
    @Schema(description = "统一对外通道国标号，原gb_device_id为空时取原始通道号")
    @NotBlank
    @Pattern(regexp = "[0-9]{20}", message = ErrorCodeConstants.VIDEO_CHANNEL_SAVE_REQ_VO_SOURCE_CHANNEL_ID_MESSAGE)
    private String gbChannelId;
    @Schema(description = "通道显示名称")
    @NotBlank
    @Size(max = 255)
    private String name;
    @Schema(description = "通道厂商")
    @Size(max = 255)
    private String manufacturer;
    @Schema(description = "通道型号")
    @Size(max = 255)
    private String model;
    @Schema(description = "归属单位")
    @Size(max = 255)
    private String owner;
    @Schema(description = "行政区划编码")
    @Size(max = 32)
    private String civilCode;
    @Schema(description = "安装位置描述")
    @Size(max = 512)
    private String address;
    @Schema(description = "目录上报父通道编码，不是数据库主键")
    @Size(max = 20)
    private String parentChannelCode;
    @Schema(description = "是否包含音频")
    @NotNull
    private Boolean hasAudio = false;
    @Schema(description = "国标云台类型，0未知")
    @NotNull
    private Integer ptzType = 0;
    @Schema(description = "经度，度")
    @DecimalMin("-180")
    @DecimalMax("180")
    private BigDecimal longitude;
    @Schema(description = "纬度，度")
    @DecimalMin("-90")
    @DecimalMax("90")
    private BigDecimal latitude;
    @Schema(description = "经纬度坐标系")
    @Size(max = 32)
    private String geoCoordSys;
    @Schema(description = "同租户GROUP组织主键")
    private Long groupId;
    @Schema(description = "同租户REGION组织主键")
    private Long regionId;
    @Schema(description = "同租户录像计划主键")
    private Long recordPlanId;
    @Schema(description = "是否支持语音广播")
    @NotNull
    private Boolean enableBroadcast = false;
}
