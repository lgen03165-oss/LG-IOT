package com.mlr.module.iot.dal.dataobject.video.platform;

import com.mlr.framework.mybatis.core.type.EncryptTypeHandler;
import com.mlr.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.LocalDateTime;
import java.util.Map;

/** 国标级联上级平台配置；密码密文存储，接口与日志不回显。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_platform", autoResultMap = true)
@KeySequence("iot_video_platform_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoPlatformDO extends TenantBaseDO {

    /** 上级平台主键。 */
    @TableId
    private Long id;
    /** 上级平台名称。 */
    private String name;
    /** 上级平台 20 位国标编码。 */
    private String serverGbId;
    /** 上级平台国标域，通常为编码前 10 位。 */
    private String serverGbDomain;
    /** 上级平台信令地址。 */
    private String serverHost;
    /** 上级平台信令端口。 */
    private Integer serverPort;
    /** 本平台在该上级中的 20 位国标编码。 */
    private String localGbId;
    /** 注册用户名，为空时使用本平台国标编码。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String username;
    /** 注册密码密文，使用 EncryptTypeHandler。 */
    @ToString.Exclude
    @TableField(typeHandler = EncryptTypeHandler.class, updateStrategy = FieldStrategy.NOT_EMPTY)
    private String password;
    /** 信令传输方式 UDP 或 TCP。 */
    private String transport;
    /** 与上级交互的 XML 字符集。 */
    private String characterSet;
    /** 注册有效期，秒。 */
    private Integer expires;
    /** 保活周期，秒。 */
    private Integer keepaliveInterval;
    /** 允许连续保活失败次数，超过判为失联。 */
    private Integer keepaliveTimeoutCount;
    /** 目录应答每包条数。 */
    private Integer catalogGroupSize;
    /** 是否允许上级下发云台与设备控制。 */
    private Boolean ptzEnabled;
    /** 推流是否启用 RTCP 保活。 */
    private Boolean rtcpEnabled;
    /** 目录变化时是否主动向上级推送通知。 */
    private Boolean autoPushCatalog;
    /** 指定发送媒体流的平台共享媒体节点，空表示按策略选择。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long mediaServerId;
    /** 向上级发送媒体流时对外公布的本端地址。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String sendStreamHost;
    /** 本平台对外声明的行政区划编码。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String civilCode;
    /** 本平台对外声明的厂商。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String manufacturer;
    /** 本平台对外声明的型号。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String model;
    /** 本平台对外声明的安装地址。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String address;
    /** 注册方式，国标目录字段。 */
    private Integer registerWay;
    /** 保密属性，国标目录字段。 */
    private Integer secrecy;
    /** 是否启用级联。 */
    private Boolean enabled;
    /** 运行态注册状态，只读。 */
    private Boolean online;
    /** 运行态最近注册成功时间，只读。 */
    private LocalDateTime lastRegisterTime;
    /** 运行态最近保活时间，只读。 */
    private LocalDateTime lastKeepaliveTime;
    /** 逐字段保留的来源元数据。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    @ToString.Exclude
    private Map<String, Object> extra;
}
