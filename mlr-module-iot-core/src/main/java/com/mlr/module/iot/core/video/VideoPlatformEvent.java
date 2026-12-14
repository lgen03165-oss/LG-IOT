package com.mlr.module.iot.core.video;

import lombok.Data;

import java.util.Map;

/**
 * 网关上报给服务端的级联事件。
 *
 * <p>归属由网关按本地登记的级联配置判定：上级平台在报文里自报的编码只用于查找配置，
 * 真正的租户与权限边界在服务端按配置复核。
 */
@Data
public class VideoPlatformEvent {

    /**
     * 事件类型。
     *
     * <p>REGISTER_RESULT 注册结果、KEEPALIVE_RESULT 保活结果、OFFLINE 失联、QUERY 上级查询、
     * CONTROL 上级下发控制、INVITE 上级点播、ACK 上级确认、BYE 上级停止、CANCEL 上级取消、
     * SUBSCRIBE 上级订阅、INFO 上级回放控制。
     */
    public enum Type {
        REGISTER_RESULT,
        KEEPALIVE_RESULT,
        OFFLINE,
        QUERY,
        CONTROL,
        INVITE,
        ACK,
        BYE,
        CANCEL,
        SUBSCRIBE,
        INFO
    }

    /** 网关实例。 */
    private String gatewayId;
    /** 级联配置主键。 */
    private Long platformId;
    /** 级联配置所属租户。 */
    private Long tenantId;
    /** 事件类型。 */
    private Type type;
    /** 关联的请求标识，命令结果类事件带回原请求标识。 */
    private String requestId;
    /** 上级请求的标识，应答时原样带回。 */
    private String inviteId;
    /** 国标命令类型，如 Catalog、DeviceInfo、RecordInfo、DeviceControl。 */
    private String cmdType;
    /** 国标命令序号。 */
    private String sn;
    /** 报文中的目标编码，可能是本平台编码或某个共享通道编码。 */
    private String targetGbId;
    /** 报文标量字段，字段名保留国标原名。 */
    private Map<String, String> payload;
    /** SIP 状态码。 */
    private Integer statusCode;
    /** 注册或订阅的有效期，秒。 */
    private Integer expires;
    /** 上级点播的媒体地址。 */
    private String rtpHost;
    /** 上级点播的媒体端口。 */
    private Integer rtpPort;
    /** 上级点播要求的 SSRC。 */
    private String ssrc;
    /** 媒体传输方式 UDP、TCP-PASSIVE 或 TCP-ACTIVE，按上级 SDP 判定。 */
    private String streamMode;
    /** 会话类型 Play 实时、Playback 回放、Download 下载。 */
    private String sessionType;
    /** 回放或下载的开始时间，ISO 本地时间。 */
    private String startTime;
    /** 回放或下载的结束时间，ISO 本地时间。 */
    private String endTime;
    /** 发生时间，毫秒时间戳。 */
    private Long timestamp;
}
