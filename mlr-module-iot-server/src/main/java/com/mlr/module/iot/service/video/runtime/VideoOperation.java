package com.mlr.module.iot.service.video.runtime;

import lombok.Data;

import java.util.*;

/** Redis持久保存的运行操作，仅可信服务写入，不直接返回管理接口。 */
@Data
public class VideoOperation {
    /** 操作类型；名称与 {@code VideoSipCommand.Type} 对应，便于直接转换。 */
    public enum Kind {
        PREVIEW,
        PLAYBACK,
        CATALOG,
        PTZ,
        RECORD_QUERY,
        DEVICE_INFO,
        DEVICE_STATUS,
        CONFIG_DOWNLOAD,
        PRESET_QUERY,
        DEVICE_CONTROL,
        DOWNLOAD,
        CASCADE_SEND,
        BROADCAST,
        DEVICE_CONFIG,
        ALARM_QUERY,
        TALK,
        CASCADE_RECEIVE,
        THIRD_PARTY,
        THIRD_PARTY_SEND,
        POSITION_QUERY
    }

    public enum State {
        PENDING,
        STARTING,
        READY,
        SUCCEEDED,
        STOPPING,
        STOPPED,
        FAILED
    }

    private String id;
    private Long tenantId;
    private Long deviceId;
    private Long channelId;
    private Long mediaServerId;
    private String gatewayId;
    private String registrationId;
    private String gbDeviceId;
    private String gbChannelId;
    private Kind kind;
    private State state;
    private String message;
    private long deadline;
    private long retainUntil;
    private String stream;
    /** 本次观看意图的码流档位，用于故障恢复。 */
    private String streamProfile = "DEFAULT";
    /** 服务端解析后的实际厂商属性，也是流复用的一部分。 */
    private String streamIdentification;
    /** 创建时的稳定默认属性，手动录像不能跟随页面切换档位。 */
    private String defaultStreamIdentification;
    /** 派生转码资源与父会话一并持久保存，清理完成后才移除。 */
    private VideoTranscode transcode;
    private String ssrc;
    private boolean sipReady;
    private boolean mediaReady;
    /** 独立 AudioOut 仅接收平台音频，不等待扬声器回推；设备声音由本人预览流收听。 */
    private boolean audioOutputTalk;
    /** INVITE协商的平台本地端口；独立扬声器发音频复用同一端口。 */
    private Integer localAudioPort;
    private boolean cleanupRequired;
    private boolean rtpRequested;
    private boolean inviteSent;
    private long cleanupDeadline;
    private boolean byeConfirmed;
    private boolean rtpClosed;
    private String streamMode;
    /** 设备是否要求校验 SSRC；关闭时按设备实际 SSRC 收流。 */
    private boolean ssrcCheck;
    /** 会话进入就绪的毫秒时间戳，用于最长时长与页面展示。 */
    private long readyAt;
    /** 是否由录像计划拉起：计划录像期间不被无人观看回收。 */
    private boolean planRecording;
    /** 告警冷启动时保留申请时长，流就绪后转为绝对截止时间。 */
    private int pendingAlarmSeconds;
    private long alarmRecordingUntil;

    /** 结束补录时仍需检查计划和手动录像的持有权。 */
    public boolean holdsAlarmRecording() {
        return alarmRecordingUntil > 0 || pendingAlarmSeconds > 0;
    }

    /** 手动录像独立持有权，持久化后应用重启仍不能因观看退出回收。 */
    private boolean manualRecording;
    /** 媒体节点上是否正在录制该流。 */
    private boolean recording;
    /** 观看租约与会话一并持久化，同一会话锁内更新，不使用进程内计数。 */
    private Map<String, VideoViewerLease> viewers = new LinkedHashMap<>();
    /** 最后一位观看者退出或到期后的回收时刻；零表示未进入空闲宽限。 */
    private long viewerIdleUntil;
    /** 级联推流：上级平台主键。 */
    private Long platformId;
    /** 级联推流：上级请求标识，应答时原样带回。 */
    private String inviteId;
    /** 级联推流：本地承载媒体的会话号，取流复用普通预览会话。 */
    private String sourceSessionId;
    /** 级联推流：上级接收地址。 */
    private String remoteHost;
    /** 级联推流：上级接收端口。 */
    private Integer remotePort;
    /** 级联推流：上级要求的 SSRC。 */
    private String remoteSsrc;
    /** 级联推流：是否 UDP 发送。 */
    private boolean remoteUdp;
    /** 下载：请求的录像起点，用于算进度。 */
    private java.time.LocalDateTime startTime;
    /** 下载：请求的录像终点。 */
    private java.time.LocalDateTime endTime;
    /** 下载倍速，1 表示原速。 */
    private int downloadSpeed = 1;
    /** 受理前建立的持久下载任务归属；流名包含本会话唯一代次。 */
    private Long recordTaskId;
    /** 首包前要求媒体节点开录；未确认停止时清理不能释放任务。 */
    private boolean downloadRecordingRequested;
    private boolean downloadRecordingStopped;
    /** 设备停止未经确认时，持久任务不能按 Redis 的资源回收推断副作用已结束。 */
    private boolean downloadDeviceStopUnconfirmed;
    /** 级联收流：上级音频是否已经转给设备，避免重复发起广播。 */
    private boolean mediaForwarded;
    /** 语音广播：音频来源所在的媒体应用名，与 stream 一起定位要发给设备的音频。 */
    private String sourceApp;
    /** APP对讲使用本人限时麦克风流，不复用租户内其他人的音频来源。 */
    private Long mobileTalkUserId;
    private String mobileTalkRequestId;
    private String mobileTalkStream;
    @lombok.ToString.Exclude
    private String mobileTalkToken;
    private long mobileTalkExpiresAt;
    private boolean mobileTalkClosed;
    /** 已由设备确认打开的原生音频会话，关闭确认前保留资源占用。 */
    private String cameraAudioSessionId;
    private Integer total;
    private Map<String, String> playUrls = new LinkedHashMap<>();
    private List<Map<String, Object>> records = new ArrayList<>();
    /** 单对象查询结果，如设备信息、设备状态、设备配置，字段名保留国标原名。 */
    private Map<String, String> payload = new LinkedHashMap<>();

    /** 是否占用媒体资源：这三类都会申请收流端口并产生媒体流，停止时必须释放。 */
    public boolean media() {
        // 对讲与收上级流也要申请收流端口，停止时同样得释放。
        return kind == Kind.PREVIEW || kind == Kind.PLAYBACK || kind == Kind.DOWNLOAD
                || kind == Kind.TALK || kind == Kind.CASCADE_RECEIVE || kind == Kind.THIRD_PARTY;
    }

    /**
     * 无人观看时是否可以回收。
     *
     * <p>只有实时预览与录像回放属于「有人在看才需要存在」。录像下载是后台取流、对讲与广播是往外送音频、
     * 收上级音频与第三方收流是别人往平台推——它们本来就没有观看者，
     * 按无人观看回收等于把正在进行的业务掐断。
     */
    public boolean closableOnNoneReader() {
        return kind == Kind.PREVIEW || kind == Kind.PLAYBACK;
    }

    /**
     * 是否是平台主动往对端发流。
     *
     * <p>这几类停发时对端不会给平台任何信令，只有媒体节点的停发回调能告诉平台一声。
     */
    public boolean outboundSend() {
        return kind == Kind.CASCADE_SEND
                || kind == Kind.BROADCAST
                || kind == Kind.TALK
                || kind == Kind.THIRD_PARTY_SEND;
    }

    public boolean terminal() {
        return state == State.FAILED || state == State.STOPPED || state == State.SUCCEEDED;
    }

    /** 已清理的历史记录保留供排查，待清理的会话和派生流继续占用额度。 */
    int resourceUnits() {
        if (transcode != null) return 2;
        return !terminal() || cleanupRequired ? 1 : 0;
    }

    /** 下次需要处理的到期时刻；健康会话无需每秒扫描或保存。 */
    public long nextSweepAt() {
        if (cleanupRequired && (terminal() || state == State.STOPPING)) return 0;
        long due = terminal() ? retainUntil : deadline;
        if (!terminal() && mobileTalkUserId != null) due = Math.min(due, mobileTalkExpiresAt);
        if (!terminal() && state != State.STOPPING && alarmRecordingUntil > 0)
            due = Math.min(due, alarmRecordingUntil);
        if (!terminal() && state != State.STOPPING && viewerIdleUntil > 0)
            due = Math.min(due, viewerIdleUntil);
        for (var lease : viewers.values()) {
            if ("ACTIVE".equals(lease.getState()))
                due = Math.min(due, terminal() || state == State.STOPPING ? 0 : lease.getExpiresAt());
            else if (lease.getRetainUntil() > 0)
                due = Math.min(due, lease.getRetainUntil());
        }
        if (transcode != null && transcode.getNextCheckAt() > 0)
            due = Math.min(due, transcode.getNextCheckAt());
        return due;
    }
}
