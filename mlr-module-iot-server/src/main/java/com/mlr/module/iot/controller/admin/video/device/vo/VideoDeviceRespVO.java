package com.mlr.module.iot.controller.admin.video.device.vo;

import java.util.List;

import lombok.*;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.framework.common.util.object.BeanUtils;

/** 视频设备响应，密钥不回显。 */
@Data
public class VideoDeviceRespVO {
    /** 当前对象已配置的监管类型，未启用时返回空数组。 */
    private List<String> noticeTypes = List.of();
    @Schema(description = "视频设备数据库主键，与国标号不同")
    private Long id;
    @Schema(description = "设备所属的 System 部门编号，未分配时为空")
    private Long deptId;
    @Schema(description = "可选Hub物联网设备主键，暂不声明外键")
    private Long iotDeviceId;
    @Schema(description = "20位数字国标父设备编码，全局活动唯一")
    private String gbDeviceId;
    @Schema(description = "设备显示名称")
    private String name;
    @Schema(description = "设备厂商")
    private String manufacturer;
    @Schema(description = "设备型号")
    private String model;
    @Schema(description = "固件版本")
    private String firmware;
    @Schema(description = "SIP信令传输UDP或TCP")
    private String transport;
    @Schema(description = "媒体传输UDP、TCP-PASSIVE或TCP-ACTIVE")
    private String streamMode;
    @Schema(description = "当前账号可见的设备通道数，缺少通道查询权限时为空")
    private Long channelCount;
    @Schema(description = "运行态设备注册地址，只读")
    private String ip;
    @Schema(description = "运行态设备注册端口，只读")
    private Integer port;
    @Schema(description = "SIP注册有效期，秒")
    private Integer expires;
    @Schema(description = "SIP XML字符集")
    private String charset;
    @Schema(description = "UDP 广播等待设备 ACK 后发流")
    private Boolean broadcastPushAfterAck;
    @Schema(description = "是否校验SSRC")
    private Boolean ssrcCheck;
    @Schema(description = "允许其他同部门设备的告警转发到本机")
    private Boolean asMessageChannel;
    @Schema(description = "同租户媒体节点主键")
    private Long mediaServerId;
    @Schema(description = "设备SDP媒体地址覆盖值")
    private String sdpHost;
    @Schema(description = "设备本地地址")
    private String localIp;
    @Schema(description = "心跳周期，秒")
    private Integer heartbeatInterval;
    @Schema(description = "允许连续心跳失败次数")
    private Integer heartbeatCount;
    @Schema(description = "目录订阅周期，秒，0关闭")
    private Integer catalogSubscribeInterval;
    @Schema(description = "告警订阅周期，秒，0关闭")
    private Integer alarmSubscribeInterval;
    @Min(0)
    @Schema(description = "移动位置订阅周期，秒，0关闭")
    private Integer mobilePositionSubscribeInterval;
    @Schema(description = "设备确认的目录订阅到期时间")
    private LocalDateTime catalogSubscribeExpireTime;
    @Schema(description = "设备确认的位置订阅到期时间")
    private LocalDateTime mobilePositionSubscribeExpireTime;
    @Schema(description = "设备确认的报警订阅到期时间")
    private LocalDateTime alarmSubscribeExpireTime;
    @Schema(description = "坐标系，如WGS84或GCJ02")
    private String geoCoordSys;
    @Schema(description = "运行态在线状态，只读")
    private Boolean online;
    @Schema(description = "运行态最后注册时间，只读")
    private LocalDateTime lastRegisterTime;
    @Schema(description = "运行态最后心跳时间，只读")
    private LocalDateTime lastKeepaliveTime;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
    @Schema(description = "是否已配置SIP密码")
    private Boolean hasPassword;
    /** 将持久化对象转换为不含密钥的接口对象。 */
    public static VideoDeviceRespVO from(VideoDeviceDO value) {
        VideoDeviceRespVO result = BeanUtils.toBean(value, VideoDeviceRespVO.class);
        result.setHasPassword(value.getSipPassword() != null && !value.getSipPassword().isEmpty());
        return result;
    }
}
