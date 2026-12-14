package com.mlr.module.iot.controller.admin.video.device.vo;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import lombok.*;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.math.BigDecimal;

/** 视频设备保存请求，仅允许配置字段。 */
@Data
public class VideoDeviceSaveReqVO {
    @Schema(description = "视频设备数据库主键，与国标号不同")
    private Long id;
    @Schema(description = "20位数字国标父设备编码，全局活动唯一")
    @NotBlank
    @Pattern(regexp = "[0-9]{20}", message = ErrorCodeConstants.VIDEO_CHANNEL_SAVE_REQ_VO_SOURCE_CHANNEL_ID_MESSAGE)
    private String gbDeviceId;
    @Schema(description = "设备显示名称")
    @NotBlank
    @Size(max = 255)
    private String name;
    @Schema(description = "设备厂商")
    @Size(max = 255)
    private String manufacturer;
    @Schema(description = "设备型号")
    @Size(max = 255)
    private String model;
    @Schema(description = "固件版本")
    @Size(max = 255)
    private String firmware;
    @Schema(description = "SIP信令传输UDP或TCP")
    @Size(max = 16)
    @NotNull
    private String transport = "UDP";
    @Schema(description = "媒体传输UDP、TCP-PASSIVE或TCP-ACTIVE")
    @Size(max = 16)
    @NotNull
    private String streamMode = "UDP";
    @Schema(description = "SIP注册有效期，秒")
    @NotNull
    @Min(1)
    private Integer expires = 3600;
    @Schema(description = "SIP XML字符集")
    @Size(max = 32)
    @NotNull
    private String charset = "GB2312";
    @Schema(description = "是否校验SSRC")
    @NotNull
    private Boolean ssrcCheck = false;
    @Schema(description = "UDP 广播等待设备 ACK 后发流")
    private Boolean broadcastPushAfterAck;
    @Schema(description = "允许其他同部门设备的告警转发到本机")
    private Boolean asMessageChannel;
    @Schema(description = "同租户媒体节点主键")
    private Long mediaServerId;
    @Schema(description = "新SIP密码，留空保留原值，服务端加密")
    @Size(max = 200)
    @ToString.Exclude
    private String sipPassword;
    @Schema(description = "设备SDP媒体地址覆盖值")
    @Size(max = 255)
    private String sdpHost;
    @Schema(description = "设备本地地址")
    @Size(max = 255)
    private String localIp;
    @Schema(description = "心跳周期，秒")
    @NotNull
    @Min(1)
    private Integer heartbeatInterval = 60;
    @Schema(description = "允许连续心跳失败次数")
    @NotNull
    @Min(1)
    private Integer heartbeatCount = 3;
    @Schema(description = "目录订阅周期，秒，0关闭")
    @NotNull
    @Min(0)
    private Integer catalogSubscribeInterval = 0;
    @Schema(description = "告警订阅周期，秒，0关闭")
    @NotNull
    @Min(0)
    private Integer alarmSubscribeInterval = 0;
    @Min(0)
    @Schema(description = "移动位置订阅周期，秒，0关闭")
    private Integer mobilePositionSubscribeInterval;
    @Schema(description = "坐标系，如WGS84或GCJ02")
    @Size(max = 32)
    private String geoCoordSys;
}
