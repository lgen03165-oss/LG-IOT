package com.mlr.module.iot.core.video;

import lombok.Data;

/** 服务端发往指定网关的信令命令，关联标识全部由服务端产生。 */
@Data
public class VideoSipCommand {
    /**
     * 命令类型。
     *
     * <p>CATALOG 目录查询、DEVICE_INFO 设备信息查询、DEVICE_STATUS 设备状态查询、CONFIG_DOWNLOAD 配置查询、
     * SUBSCRIBE_CATALOG/SUBSCRIBE_ALARM/SUBSCRIBE_POSITION 三类订阅（expires 为 0 表示退订），
     * INVITE 实时点播、PLAYBACK 录像回放、BYE 停止、PTZ 云台与前端控制、RECORD_QUERY 设备录像查询、
     * BROADCAST 语音广播邀请、BROADCAST_ANSWER 应答设备的广播点播、BROADCAST_STOP 结束广播、
     * DEVICE_CONFIG 设备基本参数下发、ALARM_QUERY 设备历史报警查询、TALK 语音对讲（双向音频）。
     */
    public enum Type {
        CATALOG,
        DEVICE_INFO,
        DEVICE_STATUS,
        CONFIG_DOWNLOAD,
        SUBSCRIBE_CATALOG,
        SUBSCRIBE_ALARM,
        SUBSCRIBE_POSITION,
        PRESET_QUERY,
        DEVICE_CONTROL,
        INVITE,
        BYE,
        PTZ,
        RECORD_QUERY,
        PLAYBACK,
        PLAYBACK_CONTROL,
        DOWNLOAD,
        BROADCAST,
        BROADCAST_ANSWER,
        BROADCAST_STOP,
        DEVICE_CONFIG,
        ALARM_QUERY,
        ALARM_FORWARD,
        TALK,
        POSITION_QUERY
    }
    /** 独立请求标识，用于幂等与响应匹配。 */
    private String requestId;
    /** 媒体会话标识，非 SIP Call-ID。 */
    private String sessionId;
    /** 目标网关实例。 */
    private String gatewayId;
    /** 可信租户主键。 */
    private Long tenantId;
    /** 父设备数据库主键。 */
    private Long deviceId;
    /** 父设备国标编码。 */
    private String gbDeviceId;
    /** 摄像头源通道国标编码，非数据库主键。 */
    private String channelGbId;
    /** 指令类型。 */
    private Type type;
    /** 媒体节点接收 RTP 的地址。 */
    private String rtpHost;
    /** 媒体节点接收 RTP 的端口。 */
    private Integer rtpPort;
    /** UDP、TCP-PASSIVE 或 TCP-ACTIVE，沿用 WVP 媒体服务器角色。 */
    private String streamMode;
    /** 服务端已解析的厂商码流属性，仅实时点播使用。 */
    private String streamIdentification;
    /** 十进制 SSRC，保留前导零。 */
    private String ssrc;
    /** 回放或录像查询开始时间，ISO 本地日期时间。 */
    private String startTime;
    /** 回放或录像查询结束时间，ISO 本地日期时间。 */
    private String endTime;
    /** 已校验的 8 字节十六进制国标 PTZ 指令。 */
    private String ptzCommand;
    /** 订阅有效期，秒；0 表示退订。仅订阅类命令使用。 */
    private Integer expires;
    /** 移动位置订阅的上报间隔，秒。 */
    private Integer interval;
    /**
     * 设备控制类型，取值见网关的控制模板：TELEBOOT 重启、RECORD 录像控制、GUARD 布防撤防、
     * ALARM_RESET 报警复位、IFRAME 强制关键帧、HOME_POSITION 看守位、DRAG_ZOOM_IN/OUT 拉框放大缩小。
     */
    private String controlType;
    /** 设备控制参数，键由网关模板校验，值会做 XML 转义，服务端不拼装原始报文。 */
    private java.util.Map<String, String> params;
    /** 回放控制动作：PAUSE 暂停、RESUME 恢复、SEEK 拖动、SPEED 倍速。 */
    private String playbackAction;
    /** 拖动的目标秒数（相对录像起点）或倍速值，按动作解释。 */
    private String playbackValue;
    /** 录像下载倍速，1 表示原速；仅下载命令使用。 */
    private Integer downloadSpeed;
    /** 设备发起的请求标识，应答与结束时原样带回；仅语音广播命令使用。 */
    private String inviteId;
    /** 应答设备点播时下发的 SDP；由服务端按媒体节点的发送端口拼装。 */
    private String sdp;
    /** 应答设备点播的 SIP 状态码。 */
    private Integer statusCode;
}
