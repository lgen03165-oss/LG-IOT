package com.mlr.module.iot.dal.dataobject.video.device;

import com.mlr.framework.tenant.core.db.TenantBaseDO;
import com.mlr.framework.mybatis.core.type.EncryptTypeHandler;
import com.baomidou.mybatisplus.annotation.*;
import lombok.*;
import java.util.Map;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import java.time.LocalDateTime;
import java.math.BigDecimal;

/** 视频设备持久化对象；租户与审计字段复用平台底座。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_device", autoResultMap = true)
@KeySequence("iot_video_device_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoDeviceDO extends TenantBaseDO {
    /** 视频设备数据库主键，与国标号不同。 */
    @TableId
    private Long id;
    /** 设备所属的 System 部门，目录同步时向新通道传递。 */
    // 通用档案更新及目录刷新不能覆盖经独立授权保存的部门。
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Long deptId;
    /** 可选Hub物联网设备主键，暂不声明外键。 */
    private Long iotDeviceId;
    /** 20位数字国标父设备编码，全局活动唯一。 */
    private String gbDeviceId;
    /** 设备显示名称。 */
    private String name;
    /** 设备厂商。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String manufacturer;
    /** 设备型号。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String model;
    /** 固件版本。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String firmware;
    /** SIP信令传输UDP或TCP。 */
    private String transport;
    /** 媒体传输UDP、TCP-PASSIVE或TCP-ACTIVE。 */
    private String streamMode;
    /** 运行态设备注册地址，只读。 */
    private String ip;
    /** 运行态设备注册端口，只读。 */
    private Integer port;
    /** SIP注册有效期，秒。 */
    private Integer expires;
    /** SIP XML字符集。 */
    private String charset;
    /** 是否校验SSRC。 */
    private Boolean ssrcCheck;
    /** 同租户媒体节点主键。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long mediaServerId;
    /** SIP鉴权密码密文，使用EncryptTypeHandler。 */
    @ToString.Exclude
    @TableField(typeHandler = EncryptTypeHandler.class, updateStrategy = FieldStrategy.NOT_EMPTY)
    private String sipPassword;
    /** 设备SDP媒体地址覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String sdpHost;
    /** 设备本地地址。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String localIp;
    /** 管理员自定义名称，非空时页面优先展示，目录同步不覆盖。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String customName;
    /** 心跳周期，秒。 */
    private Integer heartbeatInterval;
    /** 允许连续心跳失败次数。 */
    private Integer heartbeatCount;
    /** 目录订阅周期，秒，0关闭。 */
    private Integer catalogSubscribeInterval;
    /** 告警订阅周期，秒，0关闭。 */
    private Integer alarmSubscribeInterval;
    /** 移动位置订阅周期，秒，0关闭。 */
    private Integer mobilePositionSubscribeInterval;
    /** 移动位置上报间隔，秒。 */
    private Integer mobilePositionInterval;
    /** 设备是否具备移动位置上报能力。 */
    private Boolean positionCapability;
    /** 是否作为消息通道，只转发消息不参与点播。 */
    private Boolean asMessageChannel;
    /** 语音广播是否等设备 ACK 后再推流。 */
    private Boolean broadcastPushAfterAck;
    /** 设备上线后是否自动同步目录。 */
    private Boolean syncChannelOnOnline;
    /** 建档来源 MANUAL 人工、AUTO 设备自动注册、MIGRATED 旧库迁入。 */
    private String registeredSource;
    /** 坐标系，如WGS84或GCJ02。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String geoCoordSys;
    /** 运行态在线状态，只读。 */
    private Boolean online;
    /** 运行态最后注册时间，只读。 */
    private LocalDateTime lastRegisterTime;
    /** 运行态最后心跳时间，只读。 */
    private LocalDateTime lastKeepaliveTime;
    /** 最近一次确认心跳续期的注册代次，未确认的预登记和存量设备默认没有此值。 */
    private String heartbeatRegistrationId;
    /** 当前代次真实 SIP 登记截止时间，毫秒。用于区分 SIP 到期和心跳失联。 */
    private Long heartbeatSipExpiresAt;
    /** 运行态最后离线时间，只读。 */
    private LocalDateTime lastOfflineTime;
    /** 运行态目录订阅到期时间，只读；重启后据此续订。 */
    private LocalDateTime catalogSubscribeExpireTime;
    /** 运行态告警订阅到期时间，只读。 */
    private LocalDateTime alarmSubscribeExpireTime;
    /** 运行态移动位置订阅到期时间，只读。 */
    private LocalDateTime mobilePositionSubscribeExpireTime;
    /** 逐字段保留的来源元数据。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    @ToString.Exclude
    private Map<String, Object> extra;
}
