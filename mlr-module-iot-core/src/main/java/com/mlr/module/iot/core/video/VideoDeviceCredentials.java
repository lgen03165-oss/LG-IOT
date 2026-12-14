package com.mlr.module.iot.core.video;

import lombok.Data;

/** 摘要认证成功后的可信设备归属和信令配置，不包含密码。 */
@Data
public class VideoDeviceCredentials {
    /** 服务端签发的注册代次，防止旧连接离线覆盖重连状态。 */
    private String registrationId;
    /** 租户主键。 */
    private Long tenantId;
    /** 视频父设备数据库主键。 */
    private Long deviceId;
    /** 父设备国标编码。 */
    private String gbDeviceId;
    /** XML 字符集。 */
    private String charset;
    /** 注册最大有效期，秒。 */
    private Integer expires;
    /** 心跳间隔，秒。 */
    private Integer heartbeatInterval;
    /** 心跳允许丢失次数。 */
    private Integer heartbeatCount;
    /** 设备已登记的信令传输方式，仅供网关记录，实际以收包通道为准。 */
    private String transport;
    /** 恢复注册时的来源地址，仅注册快照使用。 */
    private String remoteHost;
    /** 恢复注册时的来源端口，仅注册快照使用。 */
    private Integer remotePort;
    /** 恢复注册时的注册到期毫秒时间戳，仅注册快照使用。 */
    private Long expiresAt;
    /** 恢复注册时最近一次已确认续期的心跳截止毫秒时间戳。 */
    private Long heartbeatExpiresAt;
}
