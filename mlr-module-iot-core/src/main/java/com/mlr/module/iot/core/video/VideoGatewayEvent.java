package com.mlr.module.iot.core.video;

import lombok.Data;
import java.util.List;
import java.util.Map;

/** 已认证连接的上行事件；归属来自登记会话，不接受设备 XML 自报租户。 */
@Data
public class VideoGatewayEvent {
    /** 事件所属认证注册代次，不从设备报文读取。 */
    private String registrationId;
    /** 网关接受 REGISTER 时确定的 SIP 登记截止时间，毫秒。 */
    private Long sipRegistrationExpiresAt;
    /**
     * 信令事件，不将 SIP_ACCEPTED 当成媒体已就绪。
     *
     * <p>CATALOG、RECORD_INFO 为分片结果，放在 items；DEVICE_INFO、DEVICE_STATUS、CONFIG 为单对象结果，放在 payload；
     * CATALOG_NOTIFY 为设备主动上报的目录变化（每条含 Event 字段）；ALARM、MOBILE_POSITION 为订阅或主动通知上报；
     * DEVICE_INVITE 为设备反向发起的点播（语音广播），带设备的收流地址与 SSRC；
     * ALARM_LIST 为设备对历史报警查询的分片应答。
     */
    public enum Type {
        REGISTERED,
        UNREGISTERED,
        HEARTBEAT,
        OFFLINE,
        HEARTBEAT_TIMEOUT,
        CATALOG,
        CATALOG_NOTIFY,
        RECORD_INFO,
        DEVICE_INFO,
        DEVICE_STATUS,
        CONFIG,
        ALARM,
        MOBILE_POSITION,
        PRESET_LIST,
        CONTROL_RESULT,
        MEDIA_STATUS,
        SUBSCRIBE_RESULT,
        SIP_ACCEPTED,
        SIP_FAILED,
        SESSION_ENDED,
        DEVICE_INVITE,
        DEVICE_INVITE_ACK,
        ALARM_LIST
    }
    /** 网关实例。 */
    private String gatewayId;
    /** 租户主键。 */
    private Long tenantId;
    /** 父设备数据库主键。 */
    private Long deviceId;
    /** 父设备国标编码。 */
    private String gbDeviceId;
    /** 事件种类。 */
    private Type type;
    /** 请求标识，仅从网关已发命令关联。 */
    private String requestId;
    /** 媒体会话标识。 */
    private String sessionId;
    /** SIP Call-ID。 */
    private String callId;
    /** 信令传输 UDP 或 TCP。 */
    private String transport;
    /** 实际报文来源地址。 */
    private String remoteHost;
    /** 实际报文来源端口。 */
    private Integer remotePort;
    /** 发生时间，毫秒时间戳。 */
    private Long timestamp;
    /** SIP 状态码。 */
    private Integer statusCode;
    /** 无敏感数据的失败原因。 */
    private String reason;
    /** 本次分页条目，字段名称保留 GB XML 原名，如 DeviceID、Name、Status。 */
    private List<Map<String, String>> items;
    /** 目录或录像结果总条数。 */
    private Integer total;
    /** 单对象结果，字段名保留 GB XML 原名，如 Manufacturer、Model、Firmware、Online。 */
    private Map<String, String> payload;
    /** 事件关联的通道国标编码，告警与位置上报时可能是通道而非设备。 */
    private String channelGbId;
    /** 订阅剩余有效期，秒，仅订阅结果事件使用。 */
    private Integer expires;
    /** 已校验设备 SDP 的 RTP 地址，仅允许与认证报文来源地址一致。 */
    private String rtpHost;
    /** 设备 SDP 的 RTP 监听端口，1 至 65535。 */
    private Integer rtpPort;
    /** 设备应答 SDP 中的 SSRC（y= 行）。设备可能不使用平台下发的 SSRC，收流前需要按它校正。 */
    private String ssrc;
    /** 设备发起请求的标识，应答时原样带回；仅语音广播使用。 */
    private String inviteId;
    /** 设备 SDP 的媒体传输方式：UDP、TCP-PASSIVE 或 TCP-ACTIVE。 */
    private String streamMode;
    /** 设备 SDP 的会话名，如 Play、Talk、Broadcast。 */
    private String sessionName;
}
