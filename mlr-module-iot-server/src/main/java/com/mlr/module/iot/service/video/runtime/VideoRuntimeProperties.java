package com.mlr.module.iot.service.video.runtime;

import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerSaveReqVO;
import lombok.Data;
import lombok.ToString;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** 视频运行能力配置；显式启用前不发送任何信令或媒体请求。 */
@Data
@Component
@ConfigurationProperties(prefix = "mlr.iot.video")
public class VideoRuntimeProperties {
    /** 部署声明的媒体节点，启动时按节点编码同步到媒体档案。 */
    @ToString.Exclude
    private List<VideoMediaServerSaveReqVO> mediaNodes = new ArrayList<>();
    /** 现场按MD-1205核验后登记的通道与实际音频资源；空集合不开放APP对讲。 */
    private java.util.Map<Long, String> mobileTalkVerifiedResources = new java.util.LinkedHashMap<>();
    /** 分离扬声器的设备：视频通道到同一设备 AudioOut 通道的明确对应；收听仍用本人实时观看权。 */
    private java.util.Map<Long, Long> talkAudioOutputChannels = new java.util.LinkedHashMap<>();
    /** 已核验实际移动、停止和网关有界停止的通道；目录类型不代替现场核验。 */
    private java.util.Set<Long> mobilePtzVerifiedChannels = new java.util.LinkedHashSet<>();
    /** 已实测国标常看位置保存、查询及删除的通道；与基本方向控制分别核验。 */
    private java.util.Set<Long> mobilePresetVerifiedChannels = new java.util.LinkedHashSet<>();
    /** 指定通道的设备管理接入，只保存在服务端受限配置中。 */
    @lombok.ToString.Exclude
    private java.util.Map<Long, CameraConnection> cameraConnections = new java.util.LinkedHashMap<>();
    /** 已验证设备音频转发的服务端私网地址，仅供媒体节点连接，不向APP返回。 */
    private String cameraAudioRelayHost;
    @Data
    public static class CameraConnection {
        private Long tenantId;
        private String baseUrl;
        private String username;
        @lombok.ToString.Exclude private String password;
        private int channel = 1;
        /** 显式接收设备的实时识别事件，未上报目标类型时不推断人车。 */
        private boolean eventsEnabled;
        /** 现场验证设备可直接返回JPEG后启用，供无人观看时的告警抓拍。 */
        private boolean snapshotVerified;
        private boolean autoFocusVerified;
        private boolean calibrationVerified;
        /** 实际扬声器出声后才能登记的设备原生音频发送能力。 */
        private boolean talkVerified;
    }
    private boolean enabled;
    /** 是否持久化 SIP 主动上报的告警，历史 IoT 配置默认保持开启。 */
    private boolean storeSipAlarm = true;
    /** 是否自动录制国标实时点播流。 */
    private boolean recordSip;
    /** WVP 推流全局录制开关，未设置时仍由推流档案决定。 */
    private Boolean recordPushLive;
    @lombok.ToString.Exclude private String gatewaySecret;
    @lombok.ToString.Exclude private String hookSecret;
    private String hookBaseUrl;
    /** 经运维核验的节点 HTTPS 文件入口，可含代理前缀；默认不配置、不自动新增代理。 */
    private java.util.Map<Long, String> recordFileBaseUrls = new java.util.LinkedHashMap<>();
    /** 运维完成入口 GET/HEAD/Range 鉴权及裸节点封闭验收后，才能显式加入；默认不签发文件地址。 */
    private java.util.Set<Long> recordFileIngressVerifiedNodes = new java.util.LinkedHashSet<>();
    /** 已核验私网文件目录与文件 Hook 的节点，APP逐请求授权转发；不开放裸节点地址。 */
    private java.util.Set<Long> recordFileAppProxyNodes = new java.util.LinkedHashSet<>();
    /** 节点既有虚拟目录前缀，显式登记；不从回调URL或客户端参数猜测。 */
    private java.util.Map<Long, String> recordFileAppProxyPrefixes = new java.util.LinkedHashMap<>();
    /** 每个媒体节点的独立裁剪工作器；未配置时关闭。 */
    @lombok.ToString.Exclude
    private java.util.Map<Long, ExactClipWorker> recordClipWorkers = new java.util.LinkedHashMap<>();
    @Data
    public static class ExactClipWorker {
        /** 必须与该媒体节点当前原录像目录一致；工作器只读挂载对应的同一目录。 */
        private String archiveRoot;
        private String baseUrl;
        @lombok.ToString.Exclude private String token;
    }
    private String realm = "3402000000";
    /**
     * 平台公共接入密码。
     *
     * <p>沿用 WVP 行为（2026-09-20 用户裁定）：设备自身未单独设置密码时用它校验；
     * 未登记设备也只有在配置了公共密码时才允许自动建档。留空即关闭公共密码与自动建档。
     */
    @lombok.ToString.Exclude private String publicSipPassword;
    /** 是否允许未登记设备通过公共密码自动建档。 */
    private boolean autoRegisterEnabled = true;
    /** 自动建档时按国标编码第 14~17 位推导租户；关闭则一律落到默认租户。 */
    private boolean tenantFromGbCode = true;
    /** 自动建档的默认租户，编码推导失败时使用。 */
    private Long defaultTenantId = 1L;
    /** 目录全量同步完成后，是否删除设备侧已不存在的通道。 */
    private boolean catalogRemoveMissing = true;
    /** 承载级联信令的网关实例标识；级联命令按它路由。 */
    private String platformGatewayId;
    /** 是否执行级联注册与保活；关闭后级联配置只保存不外联。 */
    private boolean platformEnabled = false;
    /** 是否执行录像计划；关闭后计划只保存不触发录像。 */
    private boolean recordPlanEnabled = true;
    /** 录像单文件切片时长，秒；0 表示用媒体节点默认值。 */
    private int recordSliceSeconds = 0;
    /** 录像保留期清理每轮每个节点处理的最大条数。 */
    private int recordCleanupBatch = 200;
    /**
     * 录像容量预算（GB），超出后淘汰最旧的未收藏录像；0 或负数表示关闭，只按保留天数清理。
     *
     * <p>不读节点磁盘：平台在节点外面，拿到的 df 读数既可能含别的业务占用、也可能因为挂载点不同而失真。
     * 按平台自己记的已录制字节做约束，口径完全可控。
     */
    private int recordBudgetGb = 0;
    /**
     * 行政区划对照表文件（CSV：{@code code,name,parentCode}，首行表头）。
     *
     * <p>支持 {@code classpath:} 前缀或绝对路径。不配只影响区划节点的名称，
     * 此时节点名就是编码本身。平台不内置全国区划数据——区划会调整，内置一份等于埋一个迟早过期的副本。
     */
    private String civilCodeFile;
    /** 告警保留天数，0 表示不清理。 */
    private int alarmKeepDays = 90;
    /** 位置轨迹保留天数，0 表示不清理。 */
    private int positionKeepDays = 30;
    /** 告警快照允许的队列等待时间，秒；超过后不再截较晚的画面。 */
    private int alarmSnapshotQueueSeconds = 10;
    private int operationTimeoutSeconds = 30;
    /** 会话最长时长，秒；0 表示不限制，由无人观看回收与显式停止决定。 */
    private int maxSessionSeconds = 0;
    /** 播放凭据有效期，秒；到期后页面重新查询会话获取新凭据。 */
    private int playTokenSeconds = 3600;
    /** 是否按需拉流：无人观看时自动停止设备取流，与 WVP stream-on-demand 一致。 */
    private boolean streamOnDemand = true;
    /** 媒体节点心跳超时倍数，超过「心跳间隔×倍数」未收到心跳判为掉线。 */
    private int nodeHeartbeatTolerance = 3;
    /** 媒体节点默认心跳间隔，秒，节点未配置时使用。 */
    private int nodeHeartbeatIntervalSeconds = 30;
    private int retentionSeconds = 600;
    /**
     * 单次语音广播的最长时长，秒。
     *
     * <p>广播是「平台一直往设备喇叭送音频」，没人停就会一直送；设个上限，忘了停也会自己结束。
     * 与最长会话时长同时配置时取更小的那个。
     */
    private int broadcastMaxSeconds = 300;
    /** 是否给在播通道自动截封面。 */
    private boolean snapshotEnabled = true;
    /** 同一通道两次封面之间的最短间隔，秒。 */
    private int snapshotIntervalSeconds = 300;
    /** 第三方 RTP 收发的最长时长，秒；到点由巡检收敛并释放端口。 */
    private int thirdPartyMaxSeconds = 3600;
    /**
     * 流不存在时是否自动向设备取流。
     *
     * <p>默认关：打开后任何人访问播放地址都会触发设备取流，等于绕过页面的权限控制。
     * 只有在播放地址本身受保护（例如只在内网、带令牌）的部署里才应打开。
     */
    private boolean autoApplyPlay = false;
    /** 是否把告警、位置、状态、目录变化外发到平台消息总线。 */
    private boolean eventPublishEnabled = true;
    /** 停用视频能力的租户；命中的租户所有视频运行操作一律拒绝。 */
    private java.util.Set<Long> disabledTenants = new java.util.HashSet<>();
    /** 已实际验证码流和双流并发的租户通道键，格式为租户编号:通道编号；默认不开启。 */
    private java.util.Set<String> dualStreamVerifiedChannels = new java.util.HashSet<>();
    private int maxOperations = 1000;
    /** 观看租约有效期，秒；浏览器冻结后必须重新授权。 */
    private int viewerLeaseSeconds = 120;
    /** 最后观看者退出后的回收宽限，秒。 */
    private int viewerIdleSeconds = 15;
    /** 单租户有效观看租约上限，与物理流额度分别计算。 */
    private int maxViewerLeases = 1000;
    /** 单用户有效观看租约上限，支持多页与分屏。 */
    private int maxViewerLeasesPerUser = 64;
    /** 每分钟单用户新增观看权请求上限，重复请求不重复占用。 */
    private int maxViewerRequestsPerMinute = 120;
    /** 有效与终态幂等结果的总保留上限，防止长时共享流无限累积租约。 */
    private int maxRetainedViewerLeases = 10000;
    private int httpTimeoutSeconds = 5;
    /** 持久下载任务默认关闭；新增表执行回查并完成准入检查后才可启用。 */
    private boolean recordTasksEnabled = false;
    /** 单批任务认领有效期，秒；数据库时间决定到期和接管。 */
    private int recordTaskClaimSeconds = 30;
    /** 已验证首包前开录能力的媒体节点，未验证节点不受理持久设备下载。 */
    private java.util.Set<Long> recordTaskRecordingVerifiedNodes = new java.util.HashSet<>();
}
