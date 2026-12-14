package com.mlr.module.iot.service.video.runtime;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;
import static com.mlr.module.iot.service.video.runtime.VideoOperation.State.*;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.runtime.vo.*;
import com.mlr.module.iot.core.messagebus.core.IotMessageBus;
import com.mlr.module.iot.core.video.*;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.device.VideoDeviceService;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.regex.Pattern;

/** 信令与媒体双确认状态机；所有资源操作绑定当前租户。 */
@Service
@RequiredArgsConstructor
@Slf4j
public class VideoRuntimeService {
    private static final String ADMIN_VIEWER_CLIENT = "admin-video-viewer";

    private final VideoRuntimeProperties properties;
    private final VideoRuntimeStore store;
    private final VideoDeviceService devices;
    private final VideoChannelService channels;
    private final VideoMediaServerService nodes;
    private final IotMessageBus bus;
    private final VideoZlmClient media;
    private final com.mlr.module.iot.service.video.record.VideoRecordService records;
    private final com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper deviceMapper;
    private final com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper channelMapper;
    @jakarta.annotation.Resource
    private com.mlr.framework.common.biz.system.permission.PermissionCommonApi permissions;
    @jakarta.annotation.Resource
    private com.mlr.module.iot.service.video.recordtask.VideoRecordTaskService recordTasks;
    @jakarta.annotation.Resource
    private com.mlr.module.iot.service.video.camera.VideoCameraAudio cameraAudio;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int SSRC_RANGE_SIZE = 10_000;
    private static final int SSRC_RECLAIM_BATCH_SIZE = 16;
    private final ThreadLocal<String> supervisionAuthority = new ThreadLocal<>();

    /** 只由机器鉴权后的监管入口调用；授权版本准确绑定观看，普通IoT入口不可借用续期。 */
    public VideoViewerRespVO supervisionViewer(String action,Long channel,Long user,String leaseId,String clientId,String requestId,String authority) {
        if(authority==null||!authority.matches("[0-9a-f-]{36}:[1-9][0-9]*:CAMERA:[1-9][0-9]*:[1-9][0-9]*")
                ||!authority.endsWith(":CAMERA:"+channel+":"+user))throw exception(INVALID_ARGUMENT);
        var previous=supervisionAuthority.get();supervisionAuthority.set(authority);
        try {
            if("acquire".equals(action))return acquireViewer(channel,clientId,requestId,user);
            var current=viewerSession(leaseId,user);
            if(current.getSession()==null||!Objects.equals(channel,current.getSession().getChannelId()))throw exception(VIDEO_OPERATION_NOT_EXISTS);
            return switch(action){case "session"->current;case "renew"->renewViewers(List.of(leaseId),user).getFirst();case "release"->releaseViewer(leaseId,user);default->throw exception(INVALID_ARGUMENT);};
        } finally {if(previous==null)supervisionAuthority.remove();else supervisionAuthority.set(previous);}
    }
    private long viewerLeaseMillis() {return Math.min(properties.getViewerLeaseSeconds(),supervisionAuthority.get()==null?Integer.MAX_VALUE:30)*1000L;}
    private boolean viewerHasPermission(VideoOperation op, VideoViewerLease lease) {
        if (lease.getWarehouseFenceDeptId() != null) {
            if (op.getKind() != VideoOperation.Kind.PREVIEW || op.getChannelId() == null
                    || !Objects.equals(lease.getUserId(), -op.getChannelId()) || !activeViewer(lease)) {
                return false;
            }
            // 围栏租约代表已核权的企业配置，回调仍须核对通道当前归属和设备来源。
            var channel = channelMapper.selectById(op.getChannelId());
            return channel != null && !Boolean.TRUE.equals(channel.getDeleted())
                    && Objects.equals(channel.getTenantId(), op.getTenantId())
                    && Objects.equals(channel.getDeviceId(), op.getDeviceId())
                    && Objects.equals(channel.getDeptId(), lease.getWarehouseFenceDeptId());
        }
        if (lease.getUserId() == null || lease.getUserId() <= 0) {
            return false;
        }
        if(lease.getSupervisionAuthority()!=null)return op.getKind()==VideoOperation.Kind.PREVIEW&&activeViewer(lease);
        return Boolean.TRUE.equals(permissions.hasAnyPermissions(lease.getUserId(),"iot:video-channel:preview").getCheckedData());
    }

    /** 媒体Hook仅接受本节点、本人有效对讲对应的独立麦克风流。 */
    public void authorizeMobileTalkPublish(Long nodeId, String stream, String token) {
        if (stream == null || !stream.matches("mic-[a-f0-9]{32}")) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        var op = store.get(stream.substring(4));
        if (op == null || op.getKind() != VideoOperation.Kind.TALK || op.terminal() || op.getState() == STOPPING
                || op.getMobileTalkUserId() == null || op.getMobileTalkExpiresAt() <= now()
                || !Objects.equals(nodeId, op.getMediaServerId()) || !Objects.equals(stream, op.getMobileTalkStream())
                || token == null || op.getMobileTalkToken() == null || !java.security.MessageDigest.isEqual(
                        token.getBytes(java.nio.charset.StandardCharsets.UTF_8), op.getMobileTalkToken().getBytes(java.nio.charset.StandardCharsets.UTF_8)))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        VideoRuntimeActor.run(op.getTenantId(), () -> {
            channels.getChannel(op.getChannelId());
            if (!Boolean.TRUE.equals(permissions.hasAnyPermissions(op.getMobileTalkUserId(), "iot:video-channel:broadcast").getCheckedData()))
                throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            return null;
        });
    }

    public void enabled() {
        if (properties.getHookBaseUrl() == null
                || properties.getHookBaseUrl().isBlank()
                || properties.getOperationTimeoutSeconds() < 1
                // WVP 的 180000 毫秒等待在这里按秒配置，仍保留等待上限。
                || properties.getOperationTimeoutSeconds() > 180
                || properties.getMaxSessionSeconds() < 0
                || properties.getMaxSessionSeconds() > 86400
                || properties.getPlayTokenSeconds() < 60
                || properties.getPlayTokenSeconds() > 86400
                || properties.getRetentionSeconds() < 1
                || properties.getRetentionSeconds() > 3600
                || properties.getMaxOperations() < 1
                || properties.getMaxOperations() > 10000
                || properties.getViewerLeaseSeconds() < 60 || properties.getViewerLeaseSeconds() > 3600
                || properties.getViewerIdleSeconds() < 1 || properties.getViewerIdleSeconds() > 300
                || properties.getMaxViewerLeases() < 1 || properties.getMaxViewerLeases() > 10000
                || properties.getMaxViewerLeasesPerUser() < 1 || properties.getMaxViewerLeasesPerUser() > 256
                || properties.getMaxViewerRequestsPerMinute() < 1 || properties.getMaxViewerRequestsPerMinute() > 1000
                || properties.getMaxRetainedViewerLeases() < properties.getMaxViewerLeases()
                || properties.getMaxRetainedViewerLeases() > 100000
                || properties.getHttpTimeoutSeconds() < 1
                || properties.isRecordTasksEnabled() && (properties.getRecordTaskClaimSeconds() < 5
                        || properties.getRecordTaskClaimSeconds() > 300)
                || properties.getRealm() == null
                || properties.getRealm().isBlank()
                || !properties.isEnabled()
                || properties.getGatewaySecret() == null
                || properties.getGatewaySecret().getBytes(StandardCharsets.UTF_8).length < 32
                || properties.getHookSecret() == null
                || properties.getHookSecret().getBytes(StandardCharsets.UTF_8).length < 32)
            throw exception(VIDEO_RUNTIME_DISABLED);
        // 按租户停用：整体开着但个别租户不给用时，在这里就拒绝，不让它占设备与媒体资源。
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId != null && properties.getDisabledTenants().contains(tenantId))
            throw exception(VIDEO_RUNTIME_DISABLED);
    }

    public VideoSessionRespVO preview(VideoRuntimeReqVO req) {
        return start(req, VideoOperation.Kind.PREVIEW);
    }

    /** 为管理端的一次观看操作生成内部标识，并沿用租户准入和同通道取流复用。 */
    public VideoViewerRespVO acquireViewer(Long channelId, String streamProfile, Long userId) {
        return acquireViewer(channelId, ADMIN_VIEWER_CLIENT, UUID.randomUUID().toString(), userId, streamProfile);
    }

    /** 获取观看权；租户准入锁在会话锁之前，重复请求不占用新增额度。 */
    public VideoViewerRespVO acquireViewer(Long channelId, String clientId, String requestId, Long userId) {
        return acquireViewer(channelId, clientId, requestId, userId, "DEFAULT");
    }

    public VideoViewerRespVO acquireViewer(Long channelId, String clientId, String requestId, Long userId,
            String streamProfile) {
        return acquireViewer(channelId, clientId, requestId, userId, streamProfile, null);
    }

    /** 仅供已验签的仓储围栏源申请分析租约，复用实时监控的默认码流。 */
    VideoViewerRespVO acquireWarehouseFenceViewer(long channelId, String clientId, String requestId, long deptId) {
        if (channelId <= 0 || deptId <= 0) {
            throw exception(INVALID_ARGUMENT);
        }
        return acquireViewer(channelId, clientId, requestId, -channelId, "DEFAULT", deptId);
    }

    private VideoViewerRespVO acquireViewer(Long channelId, String clientId, String requestId, Long userId,
            String streamProfile, Long warehouseFenceDeptId) {
        enabled();
        if (channelId == null || userId == null || clientId == null || clientId.isBlank()
                || clientId.length() > 128 || requestId == null || requestId.isBlank()
                || requestId.length() > 128) throw exception(INVALID_ARGUMENT);
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        String requestedProfile = streamProfile == null ? "DEFAULT" : streamProfile;
        if (!Set.of("DEFAULT", "MAIN", "SUB").contains(requestedProfile)) throw exception(INVALID_ARGUMENT);
        var channel = channels.getChannel(channelId);
        validatePreviewChannel(channel);
        if (warehouseFenceDeptId != null && (!Objects.equals(channel.getTenantId(), tenantId)
                || !Objects.equals(channel.getDeptId(), warehouseFenceDeptId))) {
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        }
        return store.locked("viewer-admission:" + tenantId, () -> {
            int total = 0;
            int userTotal = 0;
            int retainedTotal = 0;
            int recentRequests = 0;
            for (var candidate : store.operations()) {
                if (!Objects.equals(tenantId, candidate.getTenantId())) continue;
                for (var lease : candidate.getViewers().values()) {
                    retainedTotal++;
                    if (Objects.equals(userId, lease.getUserId()) && lease.getCreatedAt() > now() - 60000)
                        recentRequests++;
                    if (Objects.equals(userId, lease.getUserId())
                            && clientId.equals(lease.getClientId()) && requestId.equals(lease.getRequestId())) {
                        if (!channelId.equals(candidate.getChannelId())
                                || !Objects.equals(requestedProfile, viewerProfile(lease))
                                || !Objects.equals(warehouseFenceDeptId, lease.getWarehouseFenceDeptId()))
                            throw exception(INVALID_ARGUMENT);
                        return store.locked(candidate.getId(), () -> {
                            var current = owned(candidate.getId());
                            expireViewers(current);
                            store.save(current);
                            return viewerResponse(current, ownedViewer(current,lease.getId(),userId));
                        });
                    }
                    if (!candidate.terminal() && activeViewer(lease)) {
                        total++;
                        if (Objects.equals(userId, lease.getUserId())) userTotal++;
                    }
                }
            }
            if (total >= properties.getMaxViewerLeases()
                    || userTotal >= properties.getMaxViewerLeasesPerUser()
                    || retainedTotal >= properties.getMaxRetainedViewerLeases()
                    || recentRequests >= properties.getMaxViewerRequestsPerMinute()) throw exception(VIDEO_RUNTIME_BUSY);
            var session = preview(new VideoRuntimeReqVO().setChannelId(channelId).setStreamProfile(requestedProfile));
            return store.locked(session.getId(), () -> {
                var op = owned(session.getId());
                if (op.terminal() || op.getState() == STOPPING) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
                var lease = new VideoViewerLease();
                lease.setId(op.getId() + "." + UUID.randomUUID().toString().replace("-", ""));
                lease.setUserId(userId);
                lease.setClientId(clientId);
                lease.setRequestId(requestId);
                lease.setSupervisionAuthority(supervisionAuthority.get());
                lease.setWarehouseFenceDeptId(warehouseFenceDeptId);
                lease.setStreamProfile(requestedProfile);
                lease.setCreatedAt(now());
                lease.setExpiresAt(now() + viewerLeaseMillis());
                op.getViewers().put(lease.getId(), lease);
                op.setViewerIdleUntil(0);
                store.save(op);
                return viewerResponse(op, lease);
            });
        });
    }

    /** 读取有效观看权及当前资源权限，旧代次和陌生租约均不能换取播放地址。 */
    public VideoViewerRespVO viewerSession(String leaseId, Long userId) {
        enabled();
        var result = store.locked(viewerOperationId(leaseId), () -> {
            var op = owned(viewerOperationId(leaseId));
            var lease = ownedViewer(op, leaseId, userId);
            if (expireViewers(op)) store.save(op);
            return viewerResponse(op, lease);
        });
        if (!"ACTIVE".equals(result.getState()) && result.getSession() == null)
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        return result;
    }

    /** 查看当前有效租约对应的流轨道，不接受客户端提供的节点或流名。 */
    public java.util.List<Map<String, Object>> viewerTracks(String leaseId, Long userId) {
        var viewer = viewerSession(leaseId, userId);
        if (!"ACTIVE".equals(viewer.getState()) || viewer.getSession() == null
                || !"READY".equals(viewer.getSession().getState())) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        var op = owned(viewerOperationId(leaseId));
        return media.trackInformation(nodes.getMediaServer(op.getMediaServerId()), "rtp", op.getStream());
    }

    /** 恢复管理端已有租约，同一旧租约的并发恢复共享一次新租约申请。 */
    public VideoViewerRespVO recoverViewer(String leaseId, Long userId) {
        viewerOperationId(leaseId);
        // 旧租约已由服务端签发，以整条租约生成固定的内部请求号，复用租户锁内的去重检查。
        String requestId = "recover-" + UUID.nameUUIDFromBytes(leaseId.getBytes(StandardCharsets.UTF_8));
        return recoverViewer(leaseId, ADMIN_VIEWER_CLIENT, requestId, userId);
    }

    /** 仅仍有效的观看意图可从物理失败恢复；新代次重新检查资源、权限和准入。 */
    public VideoViewerRespVO recoverViewer(String leaseId, String clientId, String requestId, Long userId) {
        enabled();
        return store.locked("viewer-admission:" + TenantContextHolder.getRequiredTenantId(), () -> {
            var previous = store.locked(viewerOperationId(leaseId), () -> {
                var op = owned(viewerOperationId(leaseId));
                var lease = ownedViewer(op, leaseId, userId);
                expireViewers(op);
                store.save(op);
                if (activeViewer(lease) && !op.terminal() && op.getState() != STOPPING)
                    return viewerResponse(op, lease);
                if (op.getState() != FAILED || lease.getExpiresAt() <= now()
                        || !"REVOKED".equals(lease.getState())) throw exception(VIDEO_OPERATION_NOT_EXISTS);
                return new VideoViewerRespVO().setSession(new VideoSessionRespVO().setChannelId(op.getChannelId()).setStreamProfile(viewerProfile(lease)));
            });
            if (previous.getLeaseId() != null) return previous;
            return acquireViewer(previous.getSession().getChannelId(), clientId, requestId, userId,
                    previous.getSession().getStreamProfile());
        });
    }

    /** 旧浏览器查询必须仍持有本人有效租约，不能换取系统任务令牌。 */
    public VideoViewerRespVO browserSession(String sessionId, Long userId) {
        enabled();
        var op = owned(sessionId);
        if (op.getKind() != VideoOperation.Kind.PREVIEW || userId == null)
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        for (var lease : op.getViewers().values()) {
            if (userId.equals(lease.getUserId()) && activeViewer(lease))
                return viewerSession(lease.getId(), userId);
        }
        throw exception(VIDEO_OPERATION_NOT_EXISTS);
    }

    /** 批量续约逐项校验，失败项不泄露会话信息，也不阻断其他合法项。 */
    public List<VideoViewerRespVO> renewViewers(List<String> leaseIds, Long userId) {
        enabled();
        if (leaseIds == null || leaseIds.isEmpty() || leaseIds.size() > 64 || userId == null)
            throw exception(INVALID_ARGUMENT);
        List<VideoViewerRespVO> results = new ArrayList<>();
        for (String leaseId : leaseIds) {
            try {
                results.add(store.locked(viewerOperationId(leaseId), () -> {
                    var op = owned(viewerOperationId(leaseId));
                    var lease = ownedViewer(op, leaseId, userId);
                    expireViewers(op);
                    if (activeViewer(lease) && !op.terminal() && op.getState() != STOPPING) {
                        lease.setExpiresAt(now() + viewerLeaseMillis());
                        op.setViewerIdleUntil(0);
                    }
                    store.save(op);
                    return viewerResponse(op, lease);
                }));
            } catch (com.mlr.framework.common.exception.ServiceException ex) {
                results.add(new VideoViewerRespVO().setLeaseId(leaseId).setState("REVOKED"));
            }
        }
        return results;
    }

    /** 幂等释放自己的观看权，其他观看者与系统任务持有的流继续运行。 */
    public VideoViewerRespVO releaseViewer(String leaseId, Long userId) {
        enabled();
        return store.locked("viewer-admission:" + TenantContextHolder.getRequiredTenantId(),
                () -> store.locked(viewerOperationId(leaseId), () -> {
            var op = owned(viewerOperationId(leaseId));
            var lease = ownedViewer(op, leaseId, userId);
            expireViewers(op);
            if (activeViewer(lease) || "REVOKED".equals(lease.getState())) {
                lease.setState("RELEASED");
                lease.setRetainUntil(now() + properties.getRetentionSeconds() * 1000L);
            }
            lease.setTranscodeGeneration(null);
            if (op.getTranscode() != null) op.getTranscode().setNextCheckAt(now());
            markViewerIdle(op);
            store.save(op);
            return viewerResponse(op, lease);
        }));
    }

    private String viewerOperationId(String leaseId) {
        if (leaseId == null || leaseId.length() > 160 || !leaseId.matches("[a-zA-Z0-9-]+\\.[a-f0-9]{32}"))
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        return leaseId.substring(0, leaseId.indexOf('.'));
    }

    private VideoViewerLease ownedViewer(VideoOperation op, String leaseId, Long userId) {
        var lease = op.getViewers().get(leaseId);
        if (userId == null || lease == null || !userId.equals(lease.getUserId())
                || !Objects.equals(lease.getSupervisionAuthority(),supervisionAuthority.get()))
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        return lease;
    }

    private boolean activeViewer(VideoViewerLease lease) {
        return "ACTIVE".equals(lease.getState()) && lease.getExpiresAt() > now();
    }

    private boolean hasViewers(VideoOperation op) {
        return op.getViewers().values().stream().anyMatch(this::activeViewer);
    }

    private boolean expireViewers(VideoOperation op) {
        boolean changed = false;
        for (var lease : op.getViewers().values()) {
            if ("ACTIVE".equals(lease.getState())) {
                if (op.terminal() || op.getState() == STOPPING) lease.setState("REVOKED");
                else if (lease.getExpiresAt() <= now()) lease.setState("EXPIRED");
                if (!"ACTIVE".equals(lease.getState())) {
                    changed = true;
                    lease.setTranscodeGeneration(null);
                    if (op.getTranscode() != null) op.getTranscode().setNextCheckAt(now());
                    lease.setRetainUntil(now() + properties.getRetentionSeconds() * 1000L);
                }
            }
        }
        long previousIdleUntil = op.getViewerIdleUntil();
        markViewerIdle(op);
        return changed || op.getViewerIdleUntil() != previousIdleUntil;
    }

    private void markViewerIdle(VideoOperation op) {
        if (!op.getViewers().isEmpty() && !hasViewers(op) && op.getViewerIdleUntil() == 0)
            op.setViewerIdleUntil(now() + properties.getViewerIdleSeconds() * 1000L);
    }

    private String viewerProfile(VideoViewerLease lease) {
        return lease.getStreamProfile() == null ? "DEFAULT" : lease.getStreamProfile();
    }

    private VideoViewerRespVO viewerResponse(VideoOperation op, VideoViewerLease lease) {
        boolean active = activeViewer(lease) && !op.terminal() && op.getState() != STOPPING;
        // 只给自己的有效失败意图返回无播放地址的物理失败状态，用于区分故障与撤权。
        boolean recoverable = op.getState() == FAILED && "REVOKED".equals(lease.getState())
                && lease.getExpiresAt() > now();
        VideoSessionRespVO session = active || recoverable ? response(op) : null;
        long urlExpiresAt = Math.min(now() + properties.getPlayTokenSeconds() * 1000L, op.getDeadline());
        if (session != null && op.getState() == READY) {
            String token = cn.hutool.jwt.JWTUtil.createToken(
                    Map.of("sub", op.getId(), "aud", "iot-video-play", "tenant", op.getTenantId(),
                            "exp", urlExpiresAt / 1000, "viewer", lease.getId()),
                    properties.getHookSecret().getBytes(StandardCharsets.UTF_8));
            Map<String, String> urls = new LinkedHashMap<>();
            op.getPlayUrls().forEach((key, value) -> urls.put(key, withToken(value, token)));
            session.setPlayUrls(urls);
        }
        if (session != null) session.setStreamProfile(viewerProfile(lease))
                .setLeaseId(lease.getId()).setExpiresAt(lease.getExpiresAt())
                .setPlayUrlExpiresAt(op.getState() == READY ? urlExpiresAt / 1000 * 1000 : 0);
        return new VideoViewerRespVO().setLeaseId(lease.getId()).setSessionId(op.getId())
                .setGeneration(op.getId()).setState(lease.getState()).setExpiresAt(lease.getExpiresAt())
                .setPlayUrlExpiresAt(active && op.getState() == READY
                        ? urlExpiresAt / 1000 * 1000 : 0)
                .setSession(session);
    }

    /**
     * 发起语音对讲。
     *
     * <p>与点播共用同一套收流机制：平台先开收流端口收设备的音频，设备应答里带它的收流地址，
     * 再由对讲服务把平台侧音频发过去。设备没应答地址就不发音频，不往猜出来的地址送。
     */
    public VideoSessionRespVO talk(VideoRuntimeReqVO req) {
        return start(req, VideoOperation.Kind.TALK);
    }

    public VideoSessionRespVO playback(VideoRuntimeReqVO req) {
        validateTime(req);
        return start(req, VideoOperation.Kind.PLAYBACK);
    }

    private VideoSessionRespVO start(VideoRuntimeReqVO req, VideoOperation.Kind kind) {
        if (kind == VideoOperation.Kind.PREVIEW) {
            return store.locked("preview-stream:" + TenantContextHolder.getRequiredTenantId() + ":" + req.getChannelId(),
                    () -> startOnStream(req, kind));
        }
        return startOnStream(req, kind);
    }

    private void validatePreviewChannel(VideoChannelDO channel) {
        // 音频输出口只接收平台音频，视频预览不能占用收流端口或向设备发送 INVITE。
        if (channel.isAudioOutput()) {
            throw exception(VIDEO_CHANNEL_AUDIO_OUTPUT_ONLY);
        }
    }

    private VideoSessionRespVO startOnStream(VideoRuntimeReqVO req, VideoOperation.Kind kind) {
        enabled();
        var channel = channels.getChannel(req.getChannelId());
        if (kind == VideoOperation.Kind.PREVIEW) {
            validatePreviewChannel(channel);
        }
        if (!"GB28181".equals(channel.getSourceType()) || channel.getDeviceId() == null)
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        if (channel.getChannelType() != null && !"CHANNEL".equals(channel.getChannelType()))
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        var device = devices.getDevice(channel.getDeviceId());
        String profile = req.getStreamProfile() == null ? "DEFAULT" : req.getStreamProfile();
        if (kind != VideoOperation.Kind.PREVIEW && !"DEFAULT".equals(profile))
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        String identification = kind == VideoOperation.Kind.PREVIEW ? resolveStreamProfile(channel, profile) : null;
        String stream = streamName(device, channel, kind, req, identification);
        // 同一通道的实时流只建一次，后到的观看者复用同一路流，设备侧并发路数不会随观看人数增长。
        if (kind == VideoOperation.Kind.PREVIEW) {
            VideoSessionRespVO existing = reuse(stream);
            if (existing != null) return existing;
            if (!verifiedDualStream(channel.getId()) && store.operations().stream().anyMatch(candidate ->
                    !candidate.terminal() && candidate.getKind() == VideoOperation.Kind.PREVIEW
                            && Objects.equals(candidate.getTenantId(), TenantContextHolder.getRequiredTenantId())
                            && Objects.equals(candidate.getChannelId(), channel.getId())
                            && !Objects.equals(candidate.getStream(), stream)))
                throw exception(VIDEO_STREAM_PROFILE_UNVERIFIED);
        }
        VideoOperation op = operation(device, kind);
        op.setChannelId(channel.getId());
        op.setGbChannelId(channel.getSourceChannelId());
        if (kind == VideoOperation.Kind.TALK && properties.getTalkAudioOutputChannels().containsKey(channel.getId())) {
            var output = channels.getChannel(properties.getTalkAudioOutputChannels().get(channel.getId()));
            if (!Objects.equals(output.getDeviceId(), channel.getDeviceId()) || !Boolean.TRUE.equals(output.getOnline())
                    || !"AudioOut".equalsIgnoreCase(output.getModel())) throw exception(VIDEO_OPERATION_UNSUPPORTED);
            op.setGbChannelId(output.getSourceChannelId());
            op.setAudioOutputTalk(true);
        }
        var node = nodes.chooseMediaServer(device.getMediaServerId());
        if (!Boolean.TRUE.equals(node.getEnabled()) || !Boolean.TRUE.equals(node.getRtpEnabled()))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        op.setMediaServerId(node.getId());
        op.setStream(kind == VideoOperation.Kind.DOWNLOAD && properties.isRecordTasksEnabled()
                ? stream + "_task_" + op.getId() : stream);
        op.setStreamProfile(profile);
        op.setStreamIdentification(identification);
        op.setDefaultStreamIdentification(VideoStreamIdentification.resolve(channel.getStreamIdentification(), "DEFAULT"));
        op.setStreamMode(device.getStreamMode());
        op.setSsrcCheck(Boolean.TRUE.equals(device.getSsrcCheck()));
        op.setState(STARTING);
        op.setCleanupRequired(true);
        // 下载要算进度，把请求的区间与倍速记在登记上；其他类型这几个字段留空。
        if (kind == VideoOperation.Kind.DOWNLOAD) {
            op.setStartTime(req.getStartTime());
            op.setEndTime(req.getEndTime());
            op.setDownloadSpeed(req.getDownloadSpeed() == null ? 1 : req.getDownloadSpeed());
            if (properties.isRecordTasksEnabled()) {
                if (!properties.getRecordTaskRecordingVerifiedNodes().contains(node.getId()))
                    throw exception(VIDEO_RUNTIME_UNAVAILABLE);
                var task = recordTasks.prepareDeviceDownload(req, op.getId(), node.getId(),
                        "rtp", op.getStream(), op.getId());
                // 并发幂等请求的失败方只返回胜出任务，不能再发一次取流。
                if (!Objects.equals(task.getOperationId(), op.getId())) return persistentDownloadResponse(task);
                op.setRecordTaskId(task.getId());
                op.setDownloadRecordingRequested(true);
            }
        }
        return store.locked(
                op.getId(),
                () -> {
                    String owner = store.claimStream(op.getStream(), op.getId());
                    if (!owner.equals(op.getId())) {
                        VideoOperation current = store.get(owner);
                        if (current != null && (current.isCleanupRequired()
                                && (current.terminal() || current.getState() == STOPPING)))
                            throw exception(VIDEO_STREAM_TRANSITION);
                        if (current != null && !current.terminal()) return response(current);
                        store.releaseStream(op.getStream(), owner);
                        store.claimStream(op.getStream(), op.getId());
                    }
                    try {
                        // 多实例必须串行完成查重和保存，媒体节点调用留在锁外。
                        store.locked("ssrc-allocation", () -> {
                            op.setSsrc(ssrc(kind));
                            store.save(op);
                            return null;
                        });
                        if (op.getRecordTaskId() != null
                                && !recordTasks.beginDeviceSubmission(op.getTenantId(), op.getId()))
                            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
                        media.verifyHooks(node);
                        op.setRtpRequested(true);
                        store.save(op);
                        int port =
                                media.open(
                                        node, op.getStream(), op.getSsrc(), device.getStreamMode());
                        if (op.isAudioOutputTalk()) op.setLocalAudioPort(port);
                        VideoSipCommand command =
                                command(
                                        op,
                                        switch (kind) {
                                            case PLAYBACK -> VideoSipCommand.Type.PLAYBACK;
                                            case DOWNLOAD -> VideoSipCommand.Type.DOWNLOAD;
                                            case TALK -> VideoSipCommand.Type.TALK;
                                            default -> VideoSipCommand.Type.INVITE;
                                        });
                        if (kind == VideoOperation.Kind.DOWNLOAD)
                            command.setDownloadSpeed(
                                    Objects.requireNonNullElse(req.getDownloadSpeed(), 1));
                        command.setRtpHost(
                                node.getSdpHost() == null
                                        ? node.getStreamHost()
                                        : node.getSdpHost());
                        command.setRtpPort(port);
                        command.setSsrc(op.getSsrc());
                        command.setStreamMode(device.getStreamMode());
                        if (kind == VideoOperation.Kind.PREVIEW) command.setStreamIdentification(identification);
                        times(command, req);
                        op.setInviteSent(true);
                        store.save(op);
                        publish(command);
                        log.info("[start][会话{} {} 通道{} 流{} 节点{} 收流端口{} 方式{}]",
                                op.getId(), kind, channel.getId(), stream, node.getId(), port, device.getStreamMode());
                    } catch (RuntimeException ex) {
                        log.warn("[start][会话{} 流{} 发起失败：{} {}]",
                                op.getId(), stream, ex.getClass().getSimpleName(), ex.getMessage());
                        fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_START_ON_STREAM_MESSAGE);
                    }
                    store.save(op);
                    return response(op);
                });
    }

    /**
     * 媒体流名。
     *
     * <p>实时流沿用 WVP 口径「设备国标编码_通道编码」：同一通道的流名固定，才能按流名复用、
     * 按流名对账录像与在线状态；回放流再附上起止时间，避免不同时间段互相覆盖。
     */
    private String streamName(
            VideoDeviceDO device,
            com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO channel,
            VideoOperation.Kind kind,
            VideoRuntimeReqVO req, String identification) {
        String base = device.getGbDeviceId() + "_" + channel.getSourceChannelId();
        // 对讲是实时音频会话，没有录像起止时间，并且不能占用实时视频的流名。
        if (kind == VideoOperation.Kind.TALK) return base + "_talk_" + UUID.randomUUID().toString().replace("-", "");
        if (kind == VideoOperation.Kind.PREVIEW) return identification == null ? base
                : base + "_t" + TenantContextHolder.getRequiredTenantId() + "_" + identification.replace(':', '-');
        // 回放与下载按时间段区分，下载再加后缀，避免同一时间段的回放与下载互相覆盖。
        if (kind == VideoOperation.Kind.DOWNLOAD) base = base + "_d";
        return base
                + "_"
                + req.getStartTime().atZone(java.time.ZoneId.systemDefault()).toEpochSecond()
                + "_"
                + req.getEndTime().atZone(java.time.ZoneId.systemDefault()).toEpochSecond();
    }

    /** 仅已验证通道允许明确档位；未知属性族不做厂商参数猜测。 */
    private String resolveStreamProfile(
            com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO channel, String requested) {
        String profile = requested == null ? "DEFAULT" : requested;
        if (!Set.of("DEFAULT", "MAIN", "SUB").contains(profile)) throw exception(INVALID_ARGUMENT);
        if (!"DEFAULT".equals(profile) && !verifiedDualStream(channel.getId()))
            throw exception(VIDEO_STREAM_PROFILE_UNVERIFIED);
        try {
            return VideoStreamIdentification.resolve(channel.getStreamIdentification(), profile);
        } catch (IllegalArgumentException ex) {
            throw exception(VIDEO_STREAM_PROFILE_UNSUPPORTED);
        }
    }

    private boolean verifiedDualStream(Long channelId) {
        return properties.getDualStreamVerifiedChannels().contains(
                TenantContextHolder.getRequiredTenantId() + ":" + channelId);
    }

    /**
     * 复用同通道已有的实时流。
     *
     * <p>只复用本租户、未终结的会话；已就绪的会话必须确认媒体节点上流仍然存在，否则停掉旧会话重新建流，
     * 不能凭缓存把不存在的流当成可播。
     */
    private VideoSessionRespVO reuse(String stream) {
        String owner = store.streamOwner(stream);
        if (owner == null) return null;
        VideoOperation op = store.get(owner);
        if (op != null && ((op.terminal() && op.isCleanupRequired()) || op.getState() == STOPPING))
            throw exception(VIDEO_STREAM_TRANSITION);
        if (op == null || op.terminal()) {
            store.releaseStream(stream, owner);
            return null;
        }
        if (!Objects.equals(op.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        if (op.getState() == READY) {
            boolean absent;
            try {
                absent = media.sourceAbsent(nodes.getMediaServer(op.getMediaServerId()), "rtp", stream);
            } catch (RuntimeException ex) {
                // 查询失败不是流不存在，不能因此停止录像、级联或其他观看者。
                throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            }
            return store.locked(owner, () -> {
                // 查询期间设备仍可能挂断，必须按会话当前状态和流名归属处理。
                var current = store.get(owner);
                if (current == null || current.getState() != READY || !owner.equals(store.streamOwner(stream)))
                    throw exception(VIDEO_STREAM_TRANSITION);
                if (!absent) return response(current);
                fail(current, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_REUSE_MESSAGE);
                expireViewers(current);
                store.save(current);
                // 先收敛旧代次，不能抢占其流名后被旧 BYE 或清理关闭新流。
                throw exception(VIDEO_STREAM_TRANSITION);
            });
        }
        return response(op);
    }

    /**
     * 生成国标 SSRC。
     *
     * <p>格式沿用国标与 WVP：首位 0 实时、1 回放，中间取本平台域编码第 4~8 位，末尾 4 位序号；
     * 序号与在用会话比对去重，避免两路流用同一个 SSRC 导致收流串台。
     */
    private String ssrc(VideoOperation.Kind kind) {
        Set<String> used = new HashSet<>();
        for (VideoOperation operation : store.operations())
            if (holdsSsrc(operation))
                used.add(operation.getSsrc());
        String prefix = (kind == VideoOperation.Kind.PLAYBACK ? "1" : "0") + ssrcDomainPart();
        for (int attempt = 0; attempt < 32; attempt++) {
            String candidate = prefix + String.format(Locale.ROOT, "%04d", RANDOM.nextInt(SSRC_RANGE_SIZE));
            if (!used.contains(candidate)) return candidate;
        }
        throw exception(VIDEO_RUNTIME_BUSY);
    }

    private String ssrcDomainPart() {
        String realm = properties.getRealm();
        return realm != null && realm.length() >= 8 ? realm.substring(3, 8) : "00000";
    }

    private boolean holdsSsrc(VideoOperation op) {
        return op.getSsrc() != null && (!op.terminal() || op.isCleanupRequired());
    }

    private boolean awaitingSsrcCleanup(VideoOperation op) {
        return op.isCleanupRequired() && (op.terminal() || op.getState() == STOPPING);
    }

    /** 查询平台号段的占用快照。同一号码由多个会话持有时，在用优先于待回收。 */
    public SsrcUsage getSsrcUsage() {
        String domain = ssrcDomainPart();
        Pattern range = ssrcRangePattern(domain);
        Map<String, Boolean> occupied = new HashMap<>();
        for (VideoOperation op : store.operations()) {
            if (holdsSsrc(op) && range.matcher(op.getSsrc()).matches()) {
                occupied.merge(op.getSsrc(), !awaitingSsrcCleanup(op), Boolean::logicalOr);
            }
        }
        return new SsrcUsage(ssrcRange("0" + domain, occupied), ssrcRange("1" + domain, occupied));
    }

    private Pattern ssrcRangePattern(String domain) {
        return Pattern.compile("[01]" + Pattern.quote(domain) + "[0-9]{4}");
    }

    private SsrcRange ssrcRange(String prefix, Map<String, Boolean> occupied) {
        int active = 0;
        int pending = 0;
        for (var entry : occupied.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                if (entry.getValue()) {
                    active++;
                } else {
                    pending++;
                }
            }
        }
        return new SsrcRange(prefix, SSRC_RANGE_SIZE, active, pending, SSRC_RANGE_SIZE - active - pending);
    }

    /** 手动重试已进入清理流程的国标媒体会话。共享号码由现有状态机确认释放。 */
    public SsrcReclaimResult reclaimSsrc() {
        if (!properties.isEnabled()) {
            throw exception(VIDEO_RUNTIME_DISABLED);
        }
        int reclaimed = 0;
        int attempted = 0;
        long start = System.nanoTime();
        Pattern range = ssrcRangePattern(ssrcDomainPart());
        for (VideoOperation candidate : store.operations()) {
            // 单次请求只处理一批，避免多个媒体节点异常时长期占用 HTTP 请求线程。
            if (attempted >= SSRC_RECLAIM_BATCH_SIZE || System.nanoTime() - start >= 2_000_000_000L) {
                break;
            }
            if (!canReclaimSsrc(candidate, range)) {
                continue;
            }
            attempted++;
            try {
                if (lockedOperation(candidate, () -> {
                    // 与自动巡检和 SIP 回调使用同一把锁，锁内重新读取，避免关闭新开的流。
                    VideoOperation current = store.get(candidate.getId());
                    if (current == null || !canReclaimSsrc(current, range)) {
                        return false;
                    }
                    if (current.getStream() != null
                            && !Objects.equals(current.getId(), store.streamOwner(current.getStream()))) {
                        return false;
                    }
                    return VideoRuntimeActor.run(current.getTenantId(), () -> {
                        cleanup(current);
                        store.save(current);
                        return !current.isCleanupRequired();
                    });
                })) {
                    reclaimed++;
                }
            } catch (RuntimeException ex) {
                log.warn("[reclaimSsrc][国标媒体会话清理未确认，会话{}]", candidate.getId(), ex);
            }
        }
        return new SsrcReclaimResult(reclaimed, getSsrcUsage());
    }

    private boolean canReclaimSsrc(VideoOperation op, Pattern range) {
        if (op.getSsrc() == null || op.getKind() == null || !awaitingSsrcCleanup(op)
                || !range.matcher(op.getSsrc()).matches()) {
            return false;
        }
        // 级联、广播和第三方流由各自业务处理，手动回收沿用本服务的取流清理流程。
        return switch (op.getKind()) {
            case PREVIEW, PLAYBACK, DOWNLOAD, TALK -> true;
            default -> false;
        };
    }

    /** 单个号码段的容量、在用量、待回收量和可用量。 */
    public record SsrcRange(String prefix, int capacity, int active, int pending, int available) { }

    /** 平台分配的实时与录像回放号码段。 */
    public record SsrcUsage(SsrcRange live, SsrcRange playback) { }

    /** 本次完成清理的会话数及最新的号码占用快照。 */
    public record SsrcReclaimResult(int reclaimedSessions, SsrcUsage usage) { }

    /**
     * 流不存在时按流名自动向设备取流。
     *
     * <p>默认关闭：打开后任何人访问播放地址都会触发设备取流，等于绕过页面的权限控制。
     * 流名必须是「设备国标号_通道国标号」，对不上就不处理。
     *
     * @return 是否已经发起取流
     */
    public boolean autoApplyPlay(String stream) {
        if (!properties.isAutoApplyPlay() || stream == null) return false;
        String[] parts = stream.split("_");
        if (parts.length != 2 || !parts[0].matches("[0-9]{20}") || !parts[1].matches("[0-9]{2,20}"))
            return false;
        try {
            // 流名里的编码是媒体节点转述的，不带租户；先在忽略租户的上下文里定位，再用查到的租户执行取流。
            var device = com.mlr.module.iot.framework.tenant.IotTenantUtils.executeIgnoreAndUnwrap(
                    () -> deviceMapper.selectOne(
                            new com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX<
                                    com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO>()
                                    .eq(com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO::getGbDeviceId,
                                            parts[0])));
            if (device == null) return false;
            return Boolean.TRUE.equals(VideoRuntimeActor.run(
                    device.getTenantId(),
                    () -> {
                        var channel = channelMapper.selectOne(
                                new com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX<
                                        com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO>()
                                        .eq(com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO::getDeviceId,
                                                device.getId())
                                        .eq(com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO::getSourceChannelId,
                                                parts[1]));
                        if (channel == null) return false;
                        preview(new VideoRuntimeReqVO().setChannelId(channel.getId()));
                        return true;
                    }));
        } catch (RuntimeException ex) {
            log.warn("[autoApplyPlay][流{}自动取流失败]", stream);
            return false;
        }
    }

    /** 旧入口没有观看使用权身份，升级后失败关闭。 */
    public Map<String, String> startTranscode(String sessionId) {
        throw exception(VIDEO_OPERATION_UNSUPPORTED);
    }

    /** 旧停止入口不能证明本人使用权，升级后失败关闭。 */
    public void stopTranscode(String sessionId) {
        throw exception(VIDEO_OPERATION_UNSUPPORTED);
    }

    /** 派生使用权绑定本人观看租约；媒体调用必须在父会话锁外。 */
    public Map<String, String> startTranscode(String sessionId, String leaseId, Long userId) {
        enabled();
        var located = owned(sessionId);
        currentPlaybackChannel(located.getTenantId(), located.getChannelId(), located.getDeviceId());
        if (userId == null || !Boolean.TRUE.equals(permissions.hasAnyPermissions(
                userId, "iot:video-channel:preview").getCheckedData())) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        boolean[] launch = {false};
        var child = lockedOperation(located, () -> {
            var op = owned(sessionId);
            var lease = ownedViewer(op, leaseId, userId);
            if (op.getKind() != VideoOperation.Kind.PREVIEW) throw exception(VIDEO_OPERATION_UNSUPPORTED);
            if (!activeViewer(lease) || op.getState() != READY || op.getDeadline() <= now()
                    || !Objects.equals(op.getId(), store.streamOwner(op.getStream())))
                throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            var existing = op.getTranscode();
            if (existing != null) {
                if (existing.getState() == STOPPING || existing.getState() == FAILED || existing.getCredentialExpiresAt() <= now())
                    throw exception(VIDEO_RUNTIME_UNAVAILABLE);
                lease.setTranscodeGeneration(existing.getGeneration());
                store.save(op);
                return existing;
            }
            var node = nodes.getMediaServer(op.getMediaServerId());
            if (!Boolean.TRUE.equals(node.getEnabled()) || node.getRtspPort() == null || node.getRtmpPort() == null
                    || node.getRtspPort() < 1 || node.getRtspPort() > 65535
                    || node.getRtmpPort() < 1 || node.getRtmpPort() > 65535)
                throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            var suffix = node.getTranscodeSuffix();
            if (suffix == null || suffix.isBlank() || !suffix.matches("[0-9A-Za-z_-]+"))
                throw exception(VIDEO_OPERATION_UNSUPPORTED);
            var created = new VideoTranscode();
            created.setGeneration(UUID.randomUUID().toString().replace("-", ""));
            var prefix = op.getStream() + suffix;
            created.setStream(prefix.substring(0, Math.min(prefix.length(), 222)) + "_" + created.getGeneration());
            created.setSourceStream(op.getStream());
            created.setMediaServerId(op.getMediaServerId());
            created.setApp("rtp");
            created.setState(VideoOperation.State.STARTING);
            created.setCredentialExpiresAt(Math.min(op.getDeadline(), now() + properties.getPlayTokenSeconds() * 1000L));
            created.setCreationPending(true);
            created.setLaunchDeadline(now() + 30000);
            created.setNextCheckAt(now() + 1000);
            created.setDestination(withToken("rtmp://127.0.0.1:" + node.getRtmpPort()
                    + "/rtp/" + created.getStream(), transcodeToken(op, created, "transcode-publish", null, null)));
            String previous = lease.getTranscodeGeneration();
            op.setTranscode(created);
            lease.setTranscodeGeneration(created.getGeneration());
            if (!store.saveAndClaimTranscode(op, properties.getMaxOperations())) {
                op.setTranscode(null);
                lease.setTranscodeGeneration(previous);
                throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            }
            launch[0] = true;
            return created;
        });
        if (launch[0]) {
            String key = null;
            try {
                var node = nodes.getMediaServer(child.getMediaServerId());
                String source = withToken("rtsp://127.0.0.1:" + node.getRtspPort()
                        + "/rtp/" + child.getSourceStream(), transcodeToken(located, child, "transcode-read", null, null));
                key = media.addTranscodeSource(node, source, child.getDestination());
            } catch (RuntimeException ex) {
                log.warn("[transcode][转码创建结果未确认，会话{}]", sessionId);
            }
            String result = key;
            lockedOperation(located, () -> {
                var op = store.get(sessionId);
                if (op != null && op.getTranscode() != null
                        && child.getGeneration().equals(op.getTranscode().getGeneration())) {
                    var current = op.getTranscode();
                    if (result != null) { current.setKey(result); current.setCreationPending(false); }
                    current.setNextCheckAt(now() + 1000);
                    store.save(op);
                }
                return null;
            });
        }
        reconcileTranscode(sessionId);
        return lockedOperation(located, () -> {
            var op = owned(sessionId);
            var lease = ownedViewer(op, leaseId, userId);
            var current = op.getTranscode();
            if (!activeViewer(lease) || current == null || current.getState() == STOPPING
                    || !Objects.equals(lease.getTranscodeGeneration(), current.getGeneration()))
                throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            Map<String, String> urls = new LinkedHashMap<>();
            String token = transcodeToken(op, current, "transcode-browser", userId, leaseId);
            playUrls(nodes.getMediaServer(current.getMediaServerId()), current.getApp(), current.getStream())
                    .forEach((name, url) -> urls.put(name, withToken(url, token)));
            return urls;
        });
    }

    public void stopTranscode(String sessionId, String leaseId, Long userId) {
        enabled();
        var located = owned(sessionId);
        lockedOperation(located, () -> {
            var op = owned(sessionId);
            if (op.getKind() != VideoOperation.Kind.PREVIEW) throw exception(VIDEO_OPERATION_UNSUPPORTED);
            ownedViewer(op, leaseId, userId).setTranscodeGeneration(null);
            if (op.getTranscode() != null && !hasTranscodeViewers(op)) op.getTranscode().setState(STOPPING);
            store.save(op);
            return null;
        });
        reconcileTranscode(sessionId);
    }

    private boolean hasTranscodeViewers(VideoOperation op) {
        return op.getTranscode() != null && op.getViewers().values().stream().anyMatch(lease ->
                activeViewer(lease) && Objects.equals(lease.getTranscodeGeneration(), op.getTranscode().getGeneration()));
    }

    private String transcodeToken(VideoOperation op, VideoTranscode child, String purpose, Long userId, String leaseId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("aud", "iot-video-transcode"); claims.put("sub", op.getId());
        claims.put("tenant", op.getTenantId()); claims.put("node", child.getMediaServerId());
        claims.put("app", child.getApp()); claims.put("source", child.getSourceStream());
        claims.put("target", child.getStream()); claims.put("generation", child.getGeneration());
        claims.put("purpose", purpose); claims.put("exp", child.getCredentialExpiresAt() / 1000);
        if (userId != null) claims.put("user", userId);
        if (leaseId != null) claims.put("viewer", leaseId);
        return cn.hutool.jwt.JWTUtil.createToken(claims, properties.getHookSecret().getBytes(StandardCharsets.UTF_8));
    }

    public boolean isTranscodeStream(Long nodeId, String app, String stream) {
        try {
            var op = locate(app, stream);
            return op.getTranscode() != null && Objects.equals(nodeId, op.getTranscode().getMediaServerId())
                    && Objects.equals(stream, op.getTranscode().getStream());
        } catch (RuntimeException ex) { return false; }
    }

    public void authorizeTranscodePublish(String secret, Long nodeId, String app, String stream, String token) {
        enabled(); verifyHookSecret(secret);
        try { authorizeTranscode(nodeId, app, stream, token, true); }
        catch (RuntimeException ex) { throw exception(VIDEO_GATEWAY_UNAUTHORIZED); }
    }

    private void authorizeTranscode(Long nodeId, String app, String stream, String token, boolean publish) {
        var jwt = cn.hutool.jwt.JWTUtil.parseToken(token);
        String purpose = jwt.getPayloads().getStr("purpose");
        boolean browser = "transcode-browser".equals(purpose);
        if (!"HS256".equals(jwt.getHeader("alg")) || !cn.hutool.jwt.JWTUtil.verify(token,
                properties.getHookSecret().getBytes(StandardCharsets.UTF_8))
                || !"iot-video-transcode".equals(jwt.getPayload("aud"))
                || (publish ? !"transcode-publish".equals(purpose) : !browser && !"transcode-read".equals(purpose)))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        var op = store.get(jwt.getPayloads().getStr("sub"));
        var child = op == null ? null : op.getTranscode();
        Long expires = jwt.getPayloads().getLong("exp");
        if (child == null || expires == null || expires * 1000L <= now() || child.getCredentialExpiresAt() <= now()
                || expires > child.getCredentialExpiresAt() / 1000 || op.getState() != READY || op.getDeadline() <= now()
                || child.getState() != STARTING && child.getState() != READY || !Objects.equals(nodeId, child.getMediaServerId())
                || !Objects.equals(nodeId, jwt.getPayloads().getLong("node")) || !Objects.equals(app, child.getApp())
                || !Objects.equals(app, jwt.getPayload("app")) || !Objects.equals(child.getGeneration(), jwt.getPayload("generation"))
                || !Objects.equals(child.getSourceStream(), op.getStream())
                || !Objects.equals(child.getSourceStream(), jwt.getPayload("source"))
                || !Objects.equals(child.getStream(), jwt.getPayload("target"))
                || !Objects.equals(op.getTenantId(), jwt.getPayloads().getLong("tenant"))
                || !Objects.equals(stream, publish || browser ? child.getStream() : child.getSourceStream())
                || !Objects.equals(op.getId(), store.streamOwner(stream))
                || !Objects.equals(op.getId(), store.streamOwner(child.getStream())))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        Long browserUser = jwt.getPayloads().getLong("user");
        String viewer = jwt.getPayloads().getStr("viewer");
        if (browser && (browserUser == null || viewer == null || child.getState() != READY))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        boolean authorized = com.mlr.module.iot.framework.tenant.IotTenantUtils.executeAndUnwrap(op.getTenantId(), () -> {
            enabled(); currentPlaybackChannel(op.getTenantId(), op.getChannelId(), op.getDeviceId());
            for (var lease : op.getViewers().values()) {
                if (!activeViewer(lease) || lease.getUserId() == null
                        || !Objects.equals(child.getGeneration(), lease.getTranscodeGeneration())
                        || browser && (!Objects.equals(viewer, lease.getId()) || !Objects.equals(browserUser, lease.getUserId()))) continue;
                if (!viewerHasPermission(op,lease)) continue;
                boolean current = store.locked(op.getId(), () -> {
                    var latest = store.get(op.getId());
                    var latestLease = latest == null ? null : latest.getViewers().get(lease.getId());
                    var latestChild = latest == null ? null : latest.getTranscode();
                    return latest != null && latest.getState() == READY && latest.getDeadline() > now()
                            && latestChild != null && (latestChild.getState() == STARTING || latestChild.getState() == READY)
                            && (!browser || latestChild.getState() == READY) && expires * 1000L > now()
                            && latestChild.getCredentialExpiresAt() > now()
                            && Objects.equals(child.getGeneration(), latestChild.getGeneration())
                            && Objects.equals(op.getStream(), latest.getStream())
                            && Objects.equals(nodeId, latest.getMediaServerId())
                            && Objects.equals(op.getTenantId(), latest.getTenantId())
                            && Objects.equals(op.getChannelId(), latest.getChannelId())
                            && Objects.equals(op.getDeviceId(), latest.getDeviceId())
                            && Objects.equals(child.getApp(), latestChild.getApp())
                            && Objects.equals(child.getStream(), latestChild.getStream())
                            && Objects.equals(child.getSourceStream(), latestChild.getSourceStream())
                            && Objects.equals(op.getId(), store.streamOwner(stream))
                            && Objects.equals(op.getId(), store.streamOwner(child.getStream()))
                            && latestLease != null && activeViewer(latestLease)
                            && Objects.equals(lease.getUserId(), latestLease.getUserId())
                            && Objects.equals(child.getGeneration(), latestLease.getTranscodeGeneration());
                });
                if (current) return true;
            }
            return false;
        });
        if (!authorized) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
    }

    /** 意图先持久保存，查询、删除、关流均在父锁外；失败保留占用供后续重试。 */
    private void reconcileTranscode(String sessionId) {
        var located = store.get(sessionId);
        if (located == null) return;
        var child = lockedOperation(located, () -> {
            var op = store.get(sessionId);
            if (op == null || op.getTranscode() == null
                    || op.getTranscode().isCleanupRunning() && op.getTranscode().getNextCheckAt() > now()) return null;
            var current = op.getTranscode();
            if (op.getState() != READY || current.getState() == FAILED || !hasTranscodeViewers(op) || current.getCredentialExpiresAt() <= now())
                current.setState(STOPPING);
            if (current.getState() != STOPPING && current.getState() != FAILED && !current.isCreationPending()) {
                current.setNextCheckAt(Math.min(current.getCredentialExpiresAt(), op.getViewers().values().stream()
                        .filter(lease -> activeViewer(lease) && Objects.equals(current.getGeneration(), lease.getTranscodeGeneration()))
                        .mapToLong(VideoViewerLease::getExpiresAt).min().orElse(now() + 1000)));
                store.save(op);
                return null;
            }
            current.setCleanupRunning(true);
            current.setNextCheckAt(now() + 30000);
            store.save(op);
            return current;
        });
        if (child == null) return;
        boolean deleted = false;
        String recovered = child.getKey();
        boolean pending = child.isCreationPending();
        try {
            var node = nodes.getMediaServer(child.getMediaServerId());
            if (recovered == null) {
                recovered = media.findTranscodeKey(node, child.getDestination());
                if (recovered != null) pending = false;
            }
            if ((child.getState() == STOPPING || child.getState() == FAILED) && !pending) {
                if (recovered != null) media.deleteTranscodeSource(node, recovered);
                media.closeStream(node, child.getApp(), child.getStream());
                deleted = true;
            }
        } finally {
            boolean release = deleted, stillPending = pending;
            String key = recovered;
            lockedOperation(located, () -> {
                var op = store.get(sessionId);
                if (op == null || op.getTranscode() == null
                        || !Objects.equals(child.getGeneration(), op.getTranscode().getGeneration())) return null;
                var current = op.getTranscode();
                if (key != null && current.getKey() == null) current.setKey(key);
                if (!stillPending) current.setCreationPending(false);
                current.setCleanupRunning(false);
                current.setNextCheckAt(now() + 1000);
                if (release) {
                    op.getViewers().values().stream().filter(lease -> Objects.equals(current.getGeneration(), lease.getTranscodeGeneration()))
                            .forEach(lease -> lease.setTranscodeGeneration(null));
                    op.setTranscode(null);
                    store.saveAndReleaseTranscode(op, current.getStream());
                } else store.save(op);
                return null;
            });
        }
    }

    /**
     * 设备离线时收敛它名下的媒体会话。
     *
     * <p>设备都掉线了，会话再留着只会让页面显示"正在播"而实际没有画面；
     * 这里主动停，媒体侧的回调到了也只是重复确认。
     */
    public void releaseByDevice(Long deviceId) {
        if (deviceId == null) return;
        for (var candidate : store.operations()) {
            if (!Objects.equals(candidate.getDeviceId(), deviceId)
                    || !candidate.media()
                    || candidate.terminal()) continue;
            try {
                stop(candidate.getId());
            } catch (RuntimeException ex) {
                log.warn("[releaseByDevice][设备{}离线时会话{}停止失败]", deviceId, candidate.getId());
            }
        }
    }

    /** 按设备的当前注册绑定新建一次运行登记；供语音广播这类独立链路复用同一套归属校验。 */
    public VideoOperation newOperation(VideoDeviceDO device, VideoOperation.Kind kind) {
        return operation(device, kind, false);
    }

    /** 下发一条已由业务组装好的信令命令。 */
    public void send(VideoSipCommand command) {
        publish(command);
    }

    /** 按运行登记组装命令信封：网关、租户、设备与通道一律取登记值，不取请求自报值。 */
    public VideoSipCommand envelope(VideoOperation op, VideoSipCommand.Type type) {
        return command(op, type);
    }

    private VideoOperation operation(VideoDeviceDO device, VideoOperation.Kind kind) {
        return operation(device, kind, false);
    }

    private VideoOperation operation(
            VideoDeviceDO device, VideoOperation.Kind kind, boolean safetyStop) {
        var binding = store.binding(device.getId());
        if (binding == null
                || binding.expiresAt() <= now()
                || !Objects.equals(binding.tenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        VideoOperation op = new VideoOperation();
        op.setId(UUID.randomUUID().toString().replace("-", ""));
        op.setTenantId(TenantContextHolder.getRequiredTenantId());
        op.setDeviceId(device.getId());
        op.setGbDeviceId(device.getGbDeviceId());
        op.setGatewayId(binding.gatewayId());
        op.setRegistrationId(binding.registrationId());
        op.setKind(kind);
        op.setState(PENDING);
        op.setDeadline(now() + properties.getOperationTimeoutSeconds() * 1000L);
        op.setRetainUntil(now() + properties.getRetentionSeconds() * 1000L);
        if (safetyStop) store.save(op);
        else if (!store.saveAndAdmitOperation(op, properties.getMaxOperations())) throw exception(VIDEO_RUNTIME_BUSY);
        return op;
    }

    /**
     * 当前这台设备的目录同步状态。
     *
     * <p>同步几千个通道要几分钟，页面点完「同步目录」之后需要能看到进行到哪一步，
     * 否则只能干等。没有在同步时返回的 state 为 IDLE。
     *
     * <p>取该设备最近一次还没终结的目录会话；同一台设备同时只会有一路目录同步。
     */
    public VideoTaskRespVO catalogStatus(Long deviceId) {
        enabled();
        var device = devices.getDevice(deviceId);
        VideoOperation current = null;
        for (var op : store.operations()) {
            if (op.getKind() != VideoOperation.Kind.CATALOG
                    || !Objects.equals(op.getDeviceId(), device.getId())
                    || !Objects.equals(op.getTenantId(), device.getTenantId())) continue;
            // 优先给还在进行的那一路；都结束了就给最近一次的结果。
            if (current == null
                    || (current.terminal() && !op.terminal())
                    || (current.terminal() == op.terminal()
                            && op.getRetainUntil() > current.getRetainUntil())) current = op;
        }
        if (current == null)
            return new VideoTaskRespVO().setState("IDLE").setMessage("当前没有目录同步任务");
        return taskResponse(current);
    }

    /**
     * 设备心跳或注册的间隔统计。
     *
     * <p>只有「最后一次心跳时间」判断不了设备稳不稳：设备可能一直在掉线重连，每次看都是刚刚心跳过。
     * 这里给出相邻两次的间隔（秒），间隔忽大忽小或远超心跳周期，就是链路有问题。
     *
     * @param kind keepalive 或 register
     * @return 从旧到新，每条含时刻与距上一次的间隔秒数；不足两次时为空
     */
    public java.util.List<Map<String, Object>> deviceMoments(Long deviceId, String kind, Integer count) {
        enabled();
        if (!java.util.Set.of("keepalive", "register").contains(kind)) throw exception(INVALID_ARGUMENT);
        var device = devices.getDevice(deviceId);
        java.util.List<Long> moments = store.moments(kind, device.getId());
        java.util.List<Map<String, Object>> result = new java.util.ArrayList<>();
        for (int index = 1; index < moments.size(); index++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("time", moments.get(index));
            row.put("intervalSeconds", (moments.get(index) - moments.get(index - 1)) / 1000);
            result.add(row);
        }
        int limit = count == null || count <= 0 ? 100 : Math.min(count, 500);
        return result.size() <= limit ? result : result.subList(result.size() - limit, result.size());
    }

    public VideoTaskRespVO catalog(Long deviceId) {
        enabled();
        return taskStart(operation(devices.getDevice(deviceId), VideoOperation.Kind.CATALOG), null);
    }

    /** 查询设备基本信息（厂商、型号、固件等），结果异步回填到任务与设备档案。 */
    public VideoTaskRespVO deviceInfo(Long deviceId) {
        enabled();
        return taskStart(
                operation(devices.getDevice(deviceId), VideoOperation.Kind.DEVICE_INFO), null);
    }

    /** 查询设备运行状态（是否在线、是否布防、录像状态等）。 */
    public VideoTaskRespVO deviceStatus(Long deviceId) {
        enabled();
        return taskStart(
                operation(devices.getDevice(deviceId), VideoOperation.Kind.DEVICE_STATUS), null);
    }

    /** 查询设备基本参数配置。 */
    public VideoTaskRespVO configDownload(Long deviceId) {
        enabled();
        return taskStart(
                operation(devices.getDevice(deviceId), VideoOperation.Kind.CONFIG_DOWNLOAD), null);
    }

    /**
     * 下发订阅或退订。
     *
     * <p>订阅不建独立任务：设备回的 200 由 SUBSCRIBE_RESULT 事件直接更新设备档案上的订阅到期时间，
     * 请求标识带类型前缀，供服务端判断是哪一类订阅。expires 为 0 表示退订。
     */
    public void subscribe(VideoDeviceDO device, VideoSipCommand.Type type, int expires) {
        enabled();
        var binding = store.binding(device.getId());
        if (binding == null || binding.expiresAt() <= now())
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        VideoSipCommand command =
                new VideoSipCommand()
                        .setRequestId(subscribeRequestId(type))
                        .setGatewayId(binding.gatewayId())
                        .setTenantId(device.getTenantId())
                        .setDeviceId(device.getId())
                        .setGbDeviceId(device.getGbDeviceId())
                        .setType(type)
                        .setExpires(expires)
                        .setInterval(device.getMobilePositionInterval());
        var previous = store.subscriptionStatus(device.getId(), type.name());
        if (previous != null && "PENDING".equals(previous.state()) && previous.updatedAt() + 20_000 > now()) return;
        store.saveSubscriptionStatus(device.getId(), type.name(),
                new VideoRuntimeStore.SubscriptionStatus(command.getRequestId(), expires > 0, "PENDING", null, now()));
        try { publish(command); }
        catch (RuntimeException ex) {
            store.saveSubscriptionStatus(device.getId(), type.name(),
                    new VideoRuntimeStore.SubscriptionStatus(command.getRequestId(), expires > 0, "FAILED", null, now()));
            throw ex;
        }
    }

    /** 用设备数据范围校验后返回最近的订阅状态。 */
    public java.util.Map<String, VideoRuntimeStore.SubscriptionStatus> getSubscriptionStatuses(Long id) {
        devices.getDevice(id);
        java.util.Map<String, VideoRuntimeStore.SubscriptionStatus> results = new java.util.LinkedHashMap<>();
        for (String kind : java.util.List.of("CATALOG", "POSITION", "ALARM")) {
            var status = store.subscriptionStatus(id, "SUBSCRIBE_" + kind);
            if (status == null) continue;
            if ("PENDING".equals(status.state()) && status.updatedAt() + 20_000 <= now()) {
                status = new VideoRuntimeStore.SubscriptionStatus(status.requestId(), status.enabled(),
                        "TIMEOUT", null, status.updatedAt());
            }
            results.put(kind.toLowerCase(java.util.Locale.ROOT), status);
        }
        return results;
    }

    /** 将一条已存在的告警转发给同部门、已注册且明确开启接收的设备。 */
    public void forwardAlarm(com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO alarm, Long targetId) {
        enabled();
        if (alarm.getDeviceId() == null || Objects.equals(alarm.getDeviceId(), targetId)
                || !Objects.equals(alarm.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(INVALID_ARGUMENT);
        var source = devices.getDevice(alarm.getDeviceId());
        var target = devices.getDevice(targetId);
        var binding = store.binding(targetId);
        if (source.getDeptId() == null || !Objects.equals(source.getDeptId(), target.getDeptId())
                || !Objects.equals(source.getTenantId(), target.getTenantId())
                || !Boolean.TRUE.equals(target.getAsMessageChannel()) || !Boolean.TRUE.equals(target.getOnline())
                || binding == null || !Objects.equals(binding.tenantId(), target.getTenantId())
                || binding.expiresAt() <= now()) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("AlarmPriority", String.valueOf(Objects.requireNonNullElse(alarm.getAlarmPriority(), 1)));
        payload.put("AlarmMethod", String.valueOf(Objects.requireNonNullElse(alarm.getAlarmMethod(), 4)));
        payload.put("AlarmTime", Objects.requireNonNullElseGet(alarm.getAlarmTime(), java.time.LocalDateTime::now)
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")));
        payload.put("AlarmDescription", alarm.getAlarmDescription());
        if (alarm.getLongitude() != null) payload.put("Longitude", alarm.getLongitude().toPlainString());
        if (alarm.getLatitude() != null) payload.put("Latitude", alarm.getLatitude().toPlainString());
        publish(new VideoSipCommand().setType(VideoSipCommand.Type.ALARM_FORWARD)
                .setRequestId(UUID.randomUUID().toString().replace("-", ""))
                .setGatewayId(binding.gatewayId()).setTenantId(binding.tenantId())
                .setDeviceId(targetId).setGbDeviceId(target.getGbDeviceId()).setParams(payload));
    }

    /** 订阅命令的请求标识：前缀标明订阅类型，便于结果事件回填对应的到期时间。 */
    public static String subscribeRequestId(VideoSipCommand.Type type) {
        return "subscribe-" + type.name() + "-" + UUID.randomUUID().toString().replace("-", "");
    }

    /** 从订阅请求标识解析订阅类型；不是订阅标识时返回空。 */
    public static VideoSipCommand.Type subscribeTypeOf(String requestId) {
        if (requestId == null || !requestId.startsWith("subscribe-")) return null;
        String[] parts = requestId.split("-", 3);
        if (parts.length < 3) return null;
        try {
            return VideoSipCommand.Type.valueOf(parts[1]);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public VideoTaskRespVO recordQuery(VideoRuntimeReqVO req) {
        enabled();
        validateTime(req);
        return channelTask(req, VideoOperation.Kind.RECORD_QUERY);
    }

    /** 方向与变倍的简化入口，保持既有调用方与测试不变。 */
    /**
     * 直接下发已经编好的 8 字节国标云台指令。
     *
     * <p>用于级联：上级发来的 PTZCmd 已经是国标码，平台不重新解释含义，只校验格式后原样转给设备。
     * 校验仍然要做——不校验就等于让上级往设备发任意字节。
     */
    public VideoTaskRespVO rawPtz(Long channelId, String ptzCommand) {
        enabled();
        if (ptzCommand == null || !ptzCommand.matches("(?i)[0-9A-F]{16}"))
            throw exception(INVALID_ARGUMENT);
        var channel = channels.getChannel(channelId);
        if (channel.getDeviceId() == null) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        var device = devices.getDevice(channel.getDeviceId());
        var op = operation(device, VideoOperation.Kind.PTZ);
        op.setChannelId(channel.getId());
        op.setGbChannelId(channel.getSourceChannelId());
        return store.locked(
                op.getId(),
                () -> {
                    store.save(op);
                    try {
                        publish(
                                command(op, VideoSipCommand.Type.PTZ)
                                        .setPtzCommand(ptzCommand.toUpperCase()));
                    } catch (RuntimeException ex) {
                        fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RAW_PTZ_MESSAGE);
                    }
                    store.save(op);
                    return taskResponse(op);
                });
    }

    public VideoTaskRespVO ptz(VideoRuntimeReqVO req) {
        enabled();
        ptzCode(req.getCommand(), req.getSpeed());
        return channelTask(req, VideoOperation.Kind.PTZ);
    }

    /**
     * 完整前端控制：方向、变倍、聚焦光圈、预置位、巡航、扫描、辅助开关与雨刷。
     *
     * <p>指令在服务端编码后下发，网关只做字节校验；只有“按住才动”的指令才会由网关兜底补发停止。
     */
    public VideoTaskRespVO frontEndControl(VideoPtzReqVO req) {
        enabled();
        String code = VideoPtzCodec.encode(req);
        var channel = channels.getChannel(req.getChannelId());
        var device = devices.getDevice(channel.getDeviceId());
        boolean stop = "STOP".equalsIgnoreCase(req.getCommand());
        var op = operation(device, VideoOperation.Kind.PTZ, stop);
        op.setChannelId(channel.getId());
        op.setGbChannelId(channel.getSourceChannelId());
        return store.locked(
                op.getId(),
                () -> {
                    store.save(op);
                    try {
                        publish(command(op, VideoSipCommand.Type.PTZ).setPtzCommand(code));
                    } catch (RuntimeException ex) {
                        fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RAW_PTZ_MESSAGE);
                    }
                    store.save(op);
                    return taskResponse(op);
                });
    }

    /** 查询通道的预置位列表，结果异步回填到任务。 */
    /**
     * 查一次通道的当前位置。
     *
     * <p>与位置订阅的区别：订阅是设备按周期上报，这里是问一次答一次，用于"现在它在哪"。
     */
    public VideoTaskRespVO positionQuery(Long channelId) {
        enabled();
        var channel = channels.getChannel(channelId);
        if (channel.getDeviceId() == null) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        var device = devices.getDevice(channel.getDeviceId());
        var op = operation(device, VideoOperation.Kind.POSITION_QUERY);
        op.setChannelId(channel.getId());
        op.setGbChannelId(channel.getSourceChannelId());
        return store.locked(
                op.getId(),
                () -> {
                    store.save(op);
                    try {
                        publish(command(op, VideoSipCommand.Type.POSITION_QUERY).setInterval(5));
                    } catch (RuntimeException ex) {
                        fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RAW_PTZ_MESSAGE);
                    }
                    store.save(op);
                    return taskResponse(op);
                });
    }

    public VideoTaskRespVO presetQuery(Long channelId) {
        enabled();
        return channelTask(
                new VideoRuntimeReqVO().setChannelId(channelId), VideoOperation.Kind.PRESET_QUERY);
    }

    /**
     * 设备控制：重启、录像控制、布防撤防、报警复位、强制关键帧、看守位与拉框。
     *
     * <p>设备回 200 只代表已接收指令，不代表已执行；是否执行以设备后续的控制应答或实际状态为准。
     */
    /**
     * 下发设备基本参数。
     *
     * <p>设备回 200 只表示收到；是否真的改了要再查一次设备配置核对，本方法不替设备宣称已生效。
     */
    public VideoTaskRespVO deviceConfig(VideoDeviceControlReqVO req) {
        enabled();
        var device = devices.getDevice(req.getDeviceId());
        var op = operation(device, VideoOperation.Kind.DEVICE_CONFIG);
        return store.locked(
                op.getId(),
                () -> {
                    store.save(op);
                    try {
                        publish(
                                command(op, VideoSipCommand.Type.DEVICE_CONFIG)
                                        .setParams(req.getParams()));
                    } catch (RuntimeException ex) {
                        fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_DEVICE_CONFIG_MESSAGE);
                    }
                    store.save(op);
                    return taskResponse(op);
                });
    }

    /**
     * 查询设备里的历史报警。
     *
     * <p>结果只回给页面，不写入平台告警表：平台表记的是订阅与主动通知收到的那一份。
     */
    public VideoTaskRespVO alarmQuery(VideoRuntimeReqVO req, java.util.Map<String, String> filters) {
        enabled();
        validateTime(req);
        var channel = channels.getChannel(req.getChannelId());
        if (channel.getDeviceId() == null) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        var device = devices.getDevice(channel.getDeviceId());
        var op = operation(device, VideoOperation.Kind.ALARM_QUERY);
        return store.locked(
                op.getId(),
                () -> {
                    store.save(op);
                    try {
                        var cmd = command(op, VideoSipCommand.Type.ALARM_QUERY).setParams(filters);
                        times(cmd, req);
                        publish(cmd);
                    } catch (RuntimeException ex) {
                        fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RAW_PTZ_MESSAGE);
                    }
                    store.save(op);
                    return taskResponse(op);
                });
    }

    public VideoTaskRespVO deviceControl(VideoDeviceControlReqVO req) {
        enabled();
        var device = devices.getDevice(req.getDeviceId());
        var op = operation(device, VideoOperation.Kind.DEVICE_CONTROL);
        if (req.getChannelId() != null) {
            var channel = channels.getChannel(req.getChannelId());
            if (!Objects.equals(channel.getDeviceId(), device.getId()))
                throw exception(CHANNEL_INVALID_PARENT);
            op.setChannelId(channel.getId());
            op.setGbChannelId(channel.getSourceChannelId());
        }
        return store.locked(
                op.getId(),
                () -> {
                    store.save(op);
                    try {
                        publish(
                                command(op, VideoSipCommand.Type.DEVICE_CONTROL)
                                        .setControlType(req.getControlType())
                                        .setParams(req.getParams()));
                    } catch (RuntimeException ex) {
                        fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RAW_PTZ_MESSAGE);
                    }
                    store.save(op);
                    return taskResponse(op);
                });
    }

    private VideoTaskRespVO channelTask(VideoRuntimeReqVO req, VideoOperation.Kind kind) {
        var channel = channels.getChannel(req.getChannelId());
        var op =
                operation(
                        devices.getDevice(channel.getDeviceId()),
                        kind,
                        kind == VideoOperation.Kind.PTZ && "STOP".equals(req.getCommand()));
        op.setChannelId(channel.getId());
        op.setGbChannelId(channel.getSourceChannelId());
        return taskStart(op, req);
    }

    private VideoTaskRespVO taskStart(VideoOperation op, VideoRuntimeReqVO req) {
        return store.locked(
                op.getId(),
                () -> {
                    store.save(op);
                    try {
                        var cmd = command(op, VideoSipCommand.Type.valueOf(op.getKind().name()));
                        if (req != null) {
                            times(cmd, req);
                            if (op.getKind() == VideoOperation.Kind.PTZ)
                                cmd.setPtzCommand(ptzCode(req.getCommand(), req.getSpeed()));
                        }
                        publish(cmd);
                    } catch (RuntimeException ex) {
                        fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RAW_PTZ_MESSAGE);
                    }
                    store.save(op);
                    return taskResponse(op);
                });
    }

    /**
     * 回放控制：暂停、恢复、拖动、倍速。
     *
     * <p>只对本租户、处于回放或下载中的会话生效；下发后仍需按页面播放器实际表现判断，
     * 设备回 200 只代表收到控制。
     */
    public VideoSessionRespVO playbackControl(String sessionId, String action, String value) {
        enabled();
        var op = owned(sessionId);
        if (op.getKind() != VideoOperation.Kind.PLAYBACK
                && op.getKind() != VideoOperation.Kind.DOWNLOAD)
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        if (op.terminal()) throw exception(VIDEO_OPERATION_NOT_EXISTS);
        return store.locked(
                sessionId,
                () -> {
                    var current = store.get(sessionId);
                    if (current == null || current.terminal())
                        throw exception(VIDEO_OPERATION_NOT_EXISTS);
                    publish(
                            command(current, VideoSipCommand.Type.PLAYBACK_CONTROL)
                                    .setRequestId(UUID.randomUUID().toString().replace("-", ""))
                                    .setPlaybackAction(action)
                                    .setPlaybackValue(value));
                    return response(current);
                });
    }

    /**
     * 录像下载：按时间段从设备取流并在媒体节点录制。
     *
     * <p>与回放分开标记：下载会在媒体节点上生成文件，完成后由录像回调落成云录像索引；
     * 下载中的会话不参与实时流复用。
     */
    public VideoSessionRespVO download(VideoRuntimeReqVO req) {
        enabled();
        validateTime(req);
        if (req.getDownloadSpeed() != null
                && (req.getDownloadSpeed() < 1 || req.getDownloadSpeed() > 16))
            throw exception(INVALID_ARGUMENT);
        if (properties.isRecordTasksEnabled()) {
            if (req.getRequestId() == null || !req.getRequestId().matches("[A-Za-z0-9_.:-]{1,128}"))
                throw exception(INVALID_ARGUMENT);
            var existing = recordTasks.findDeviceDownload(req);
            if (existing != null) return persistentDownloadResponse(existing);
        }
        return start(req, VideoOperation.Kind.DOWNLOAD);
    }

    /** 持久结果不依赖 Redis 尚有会话，也不再次签发未核验文件地址。 */
    private VideoSessionRespVO persistentDownloadResponse(
            com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskDO task) {
        return new VideoSessionRespVO().setId(task.getOperationId()).setRecordTaskId(task.getId())
                .setChannelId(task.getChannelId()).setRecordTaskState(task.getState())
                .setState(switch (task.getState()) {
                    case "FAILED", "PARTIAL" -> "FAILED";
                    case "CANCELLED", "SUCCEEDED" -> "STOPPED";
                    default -> "STARTING";
                })
                .setMessage("下载任务已受理，最终文件仍须核验").setPlayUrls(Map.of());
    }

    /** 按当前用户与当前权限回查持久任务，不签发文件地址。 */
    public VideoSessionRespVO recordTask(Long taskId) {
        return persistentDownloadResponse(recordTasks.get(taskId));
    }

    /** 返回任务关联录像编号；实际文件由录像接口再次校验并签发。 */
    public java.util.List<Long> recordTaskFiles(Long taskId) {
        return recordTasks.completedDeviceRecordIds(taskId);
    }

    /** 显式取消后台任务，外部停止确认由恢复任务继续收敛。 */
    public void cancelRecordTask(Long taskId) {
        recordTasks.cancel(taskId);
    }

    /** 告警复用默认码流。零秒只给抓图保留短暂的就绪时间，正数从媒体就绪开始计时。 */
    public String openAlarmStream(com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO channel, int seconds) {
        enabled();
        Long tenant = TenantContextHolder.getRequiredTenantId();
        if (!tenant.equals(channel.getTenantId()) || seconds < 0 || seconds > 300) throw exception(INVALID_ARGUMENT);
        return store.locked("preview-stream:" + tenant + ":" + channel.getId(), () -> {
            var session = preview(new VideoRuntimeReqVO().setChannelId(channel.getId()));
            return store.locked(session.getId(), () -> {
                var op = store.get(session.getId());
                if (op == null || op.terminal() || op.getState() == STOPPING
                        || !tenant.equals(op.getTenantId()) || !Objects.equals(channel.getId(), op.getChannelId())
                        || !Objects.equals(channel.getDeviceId(), op.getDeviceId())
                        || !Objects.equals(channel.getSourceChannelId(), op.getGbChannelId()))
                    throw exception(VIDEO_OPERATION_NOT_EXISTS);
                op.setViewerIdleUntil(Math.max(op.getViewerIdleUntil(), now() + 15000));
                if (seconds > 0) {
                    op.setPendingAlarmSeconds(Math.max(op.getPendingAlarmSeconds(), seconds));
                    startReadyPlanRecording(op);
                }
                store.save(op);
                return op.getId();
            });
        });
    }

    /** 在会话锁内到期释放。媒体停录失败时保留持有权，由后续巡检再次确认。 */
    private void expireAlarmRecording(VideoOperation op) {
        if (op.terminal() || op.getState() == STOPPING || op.getAlarmRecordingUntil() <= 0
                || op.getAlarmRecordingUntil() > now()) return;
        if (!op.isPlanRecording() && !op.isManualRecording()) {
            if (op.isRecording()) {
                media.stopRecord(nodes.getMediaServer(op.getMediaServerId()), "rtp", op.getStream());
                op.setRecording(false);
            }
            if (!hasViewers(op) && !hasCascadeConsumer(op.getId()))
                op.setViewerIdleUntil(now() + properties.getViewerIdleSeconds() * 1000L);
        }
        op.setAlarmRecordingUntil(0);
    }

    /**
     * 按计划开启通道录像。
     *
     * <p>录像需要有流：没有流就先按预览拉起一路，并把会话标记为计划录像，使它不被“无人观看”回收；
     * 已在播的流直接复用，不额外占用设备通道。媒体流未就绪时由就绪回调开录，开启失败时由下一轮调度复核。
     */
    public void startPlanRecording(
            com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO channel) {
        enabled();
        store.locked("preview-stream:" + TenantContextHolder.getRequiredTenantId() + ":" + channel.getId(), () -> {
            startPlanRecordingOnStream(channel);
            return null;
        });
    }

    private void startPlanRecordingOnStream(
            com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO channel) {
        VideoSessionRespVO session = preview(new VideoRuntimeReqVO().setChannelId(channel.getId()));
        store.locked(
                session.getId(),
                () -> {
                    var op = store.get(session.getId());
                    if (op == null || op.terminal() || op.getState() == STOPPING) return null;
                    if (!op.isPlanRecording()) {
                        op.setPlanRecording(true);
                    }
                    startReadyPlanRecording(op);
                    store.save(op);
                    return null;
                });
    }

    /**
     * 按计划停止通道录像。
     *
     * <p>只停录像与计划标记；流是否继续由是否还有人观看决定：有人在看就继续播，无人观看时按
     * 按需拉流策略自动回收，不会因为计划结束而打断正在观看的画面。
     */
    public void stopPlanRecording(
            com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO channel) {
        enabled();
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        // 按原会话定位，通道解绑或删除后仍能撤销旧计划，不能依赖现有设备生成流名。
        for (var candidate : store.operations()) {
            if (!candidate.isPlanRecording() || candidate.terminal()
                    || !Objects.equals(candidate.getTenantId(), tenantId)
                    || !Objects.equals(candidate.getChannelId(), channel.getId())) continue;
            lockedOperation(candidate, () -> {
                var op = store.get(candidate.getId());
                if (op == null || op.terminal() || !op.isPlanRecording()
                        || !Objects.equals(op.getTenantId(), tenantId)) return null;
                if (op.isRecording() && !op.holdsAlarmRecording() && !op.isManualRecording()) {
                    try {
                        media.stopRecord(nodes.getMediaServer(op.getMediaServerId()),
                                op.getSourceApp() == null ? "rtp" : op.getSourceApp(), op.getStream());
                    } catch (RuntimeException ex) {
                        log.warn("[stopPlanRecording][通道{}停止录像失败]", channel.getId());
                        // 节点未确认停录时继续保护流，下一轮计划调度重试。
                        return null;
                    }
                    op.setRecording(false);
                }
                op.setPlanRecording(false);
                if (!hasViewers(op) && !op.isManualRecording() && !hasCascadeConsumer(op.getId()))
                    op.setViewerIdleUntil(now() + properties.getViewerIdleSeconds() * 1000L);
                store.save(op);
                return null;
            });
        }
    }

    /** 手动录像与计划分别持有同一物理录制，最后录制持有者退出才停止媒体录像。 */
    public boolean manualRecordingStatus(Long channelId) {
        enabled();
        channels.getChannel(channelId);
        Long tenant = TenantContextHolder.getRequiredTenantId();
        return store.operations().stream().anyMatch(op -> Objects.equals(op.getTenantId(), tenant)
                && Objects.equals(op.getChannelId(), channelId) && !op.terminal() && op.isManualRecording());
    }

    public void manualRecording(String id, boolean active) {
        enabled();
        var located = store.get(id);
        if (located == null) throw exception(VIDEO_OPERATION_NOT_EXISTS);
        lockedOperation(located, () -> {
            var op = store.get(id);
            if (op == null || !Objects.equals(op.getTenantId(), TenantContextHolder.getRequiredTenantId()))
                throw exception(VIDEO_OPERATION_NOT_EXISTS);
            channels.getChannel(op.getChannelId());
            if (op.getState() != READY || (op.getKind() != VideoOperation.Kind.PREVIEW
                    && op.getKind() != VideoOperation.Kind.THIRD_PARTY))
                throw exception(VIDEO_OPERATION_UNSUPPORTED);
            if (active && op.getKind() == VideoOperation.Kind.PREVIEW && !op.isManualRecording()
                    && !Objects.equals(op.getStreamIdentification(), op.getDefaultStreamIdentification()))
                throw exception(VIDEO_RECORD_PROFILE_UNSUPPORTED);
            String app = op.getSourceApp() == null ? "rtp" : op.getSourceApp();
            if (active) {
                if (op.isManualRecording() && op.isRecording()) return null;
                if (!op.isRecording())
                    media.startRecord(nodes.getMediaServer(op.getMediaServerId()), app, op.getStream(),
                            properties.getRecordSliceSeconds());
                op.setRecording(true);
                op.setManualRecording(true);
                op.setViewerIdleUntil(0);
            } else {
                if (!op.isManualRecording()) return null;
                // 未确认停止时保留原持有权并向调用方报错，重试不会误停计划或误回收流。
                if (!op.isPlanRecording() && !op.holdsAlarmRecording() && op.isRecording()) {
                    media.stopRecord(nodes.getMediaServer(op.getMediaServerId()), app, op.getStream());
                    op.setRecording(false);
                }
                op.setManualRecording(false);
                if (!op.isPlanRecording() && !op.holdsAlarmRecording() && !hasViewers(op) && !hasCascadeConsumer(id))
                    op.setViewerIdleUntil(now() + properties.getViewerIdleSeconds() * 1000L);
            }
            store.save(op);
            return null;
        });
    }

    public VideoSessionRespVO session(String id) {
        enabled();
        return response(owned(id));
    }

    /** 浏览器回放、下载和对讲收听凭据绑定调用者，按当前会话权限签发。 */
    public VideoSessionRespVO browserPlaybackSession(String id, Long userId) {
        enabled();
        if (userId == null || userId <= 0) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        var op = owned(id);
        if (op.getRecordTaskId() != null) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        String permission = browserPlaybackPermission(op.getKind());
        Long tenantId = op.getTenantId(), channelId = op.getChannelId(), deviceId = op.getDeviceId();
        Long nodeId = op.getMediaServerId();
        String stream = op.getStream();
        VideoOperation.Kind kind = op.getKind();
        if (!Boolean.TRUE.equals(permissions.hasAnyPermissions(userId, permission).getCheckedData()))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        currentPlaybackChannel(tenantId, channelId, deviceId);
        return store.locked(id, () -> {
            var current = store.get(id);
            if (current == null || !Objects.equals(tenantId, current.getTenantId())
                    || !Objects.equals(channelId, current.getChannelId())
                    || !Objects.equals(deviceId, current.getDeviceId()) || current.getKind() != kind
                    || !Objects.equals(nodeId, current.getMediaServerId())
                    || !Objects.equals(stream, current.getStream()))
                throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            var result = response(current);
            if (current.getState() == READY) {
                if (current.getDeadline() <= now() || !Objects.equals(id, store.streamOwner(stream)))
                    throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                Map<String, String> urls = new LinkedHashMap<>();
                String token = purposePlayToken(current, properties, "browser", userId);
                current.getPlayUrls().forEach((key, value) -> urls.put(key, withToken(value, token)));
                result.setPlayUrls(urls);
            }
            return result;
        });
    }

    private String browserPlaybackPermission(VideoOperation.Kind kind) {
        if (kind == VideoOperation.Kind.PLAYBACK) return "iot:video-channel:playback";
        if (kind == VideoOperation.Kind.DOWNLOAD) return "iot:video-channel:download";
        if (kind == VideoOperation.Kind.TALK) return "iot:video-channel:broadcast";
        throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
    }

    private void currentPlaybackChannel(Long tenantId, Long channelId, Long deviceId) {
        var channel = channelId == null ? null : channelMapper.selectById(channelId);
        var device = deviceId == null ? null : devices.getDevice(deviceId);
        if (channel == null || Boolean.TRUE.equals(channel.getDeleted())
                || !Objects.equals(channelId, channel.getId())
                || !Objects.equals(tenantId, channel.getTenantId())
                || !Objects.equals(deviceId, channel.getDeviceId())
                || device == null || Boolean.TRUE.equals(device.getDeleted())
                || !Objects.equals(deviceId, device.getId()) || !Objects.equals(tenantId, device.getTenantId()))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
    }

    /** 将已成功查询的设备心跳参数同步到档案，其他 BasicParam 字段仅供查看。 */
    public void applyBasicConfig(String requestId, Long deviceId) {
        enabled();
        var op = owned(requestId);
        if (op.getKind() != VideoOperation.Kind.CONFIG_DOWNLOAD || op.getState() != VideoOperation.State.SUCCEEDED
                || !Objects.equals(op.getDeviceId(), deviceId) || op.getPayload() == null)
            throw exception(INVALID_ARGUMENT);
        Integer interval = reportedHeartbeat(op.getPayload(), "HeartBeatInterval", 86_400);
        Integer count = reportedHeartbeat(op.getPayload(), "HeartBeatCount", 255);
        if (interval == null && count == null) throw exception(INVALID_ARGUMENT);
        var update = new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<
                com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO>()
                .eq(com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO::getId, deviceId)
                .eq(com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO::getTenantId, op.getTenantId())
                .set(interval != null, com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO::getHeartbeatInterval, interval)
                .set(count != null, com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO::getHeartbeatCount, count);
        if (deviceMapper.update(null, update) != 1) throw exception(INVALID_ARGUMENT);
    }

    /** 心跳字段只接受正整数，避免异常设备回包修改离线判定。 */
    private Integer reportedHeartbeat(Map<String, String> payload, String field, int max) {
        String value = payload.getOrDefault("BasicParam/" + field, payload.get(field));
        if (value == null || !value.trim().matches("[0-9]{1,6}")) return null;
        int parsed = Integer.parseInt(value.trim());
        return parsed > 0 && parsed <= max ? parsed : null;
    }

    public VideoTaskRespVO task(String id) {
        enabled();
        return taskResponse(owned(id));
    }

    private VideoOperation owned(String id) {
        var op = store.get(id);
        if (op == null
                || !Objects.equals(op.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        // 每次读取还需验证关联对象未删除，不能凭旧会话跨过当前资源权限边界。
        if (op.getMobileTalkUserId() != null && !Objects.equals(op.getMobileTalkUserId(),
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        devices.getDevice(op.getDeviceId());
        if (op.getChannelId() != null) channels.getChannel(op.getChannelId());
        return op;
    }

    public VideoSessionRespVO stop(String id) {
        enabled();
        var located = owned(id);
        return stopLocated(located, false);
    }

    /** 本人原代停止不依赖重新获得开始权限、通道在线或对象仍可查询。 */
    public VideoSessionRespVO stopMobileTalk(String id) {
        enabled();
        return stopLocated(mobileTalkForStop(id), true);
    }

    private VideoOperation mobileTalkForStop(String id) {
        var op = store.get(id);
        if (op == null || op.getKind() != VideoOperation.Kind.TALK || op.getMobileTalkUserId() == null
                || !Objects.equals(op.getTenantId(), TenantContextHolder.getRequiredTenantId())
                || !Objects.equals(op.getMobileTalkUserId(), com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        return op;
    }

    private VideoSessionRespVO stopLocated(VideoOperation located, boolean mobile) {
        String id = located.getId();
        return lockedOperation(
                located,
                () -> {
                    var op = mobile ? mobileTalkForStop(id) : owned(id);
                    if (!op.media()) throw exception(INVALID_ARGUMENT);
                    if (op.getRecordTaskId() != null) throw exception(VIDEO_OPERATION_UNSUPPORTED);
                    if (op.isPlanRecording() || op.holdsAlarmRecording() || op.isManualRecording() || hasCascadeConsumer(op.getId()) || hasViewers(op))
                        throw exception(VIDEO_RUNTIME_BUSY);
                    log.info("[stop][会话{} 流{} 收到停止请求，当前状态{}]", op.getId(), op.getStream(), op.getState());
                    if (!op.terminal() || op.isCleanupRequired()) {
                        if (!op.terminal()) op.setState(STOPPING);
                        cleanup(op);
                        if (!op.isCleanupRequired()) op.setState(STOPPED);
                        store.save(op);
                    }
                    if (op.getState() == FAILED && !op.isCleanupRequired()) {
                        op.setState(STOPPED);
                        store.save(op);
                    }
                    return response(op);
                });
    }

    /**
     * 设备上报媒体状态（回放或下载播放完毕，NotifyType=121）。
     *
     * <p>按正常结束收敛会话：既不当成失败，也不留着占用收流端口。
     */
    public void mediaStatus(VideoGatewayEvent event) {
        enabled();
        String id = event.getSessionId();
        if (id == null) return;
        store.locked(
                id,
                () -> {
                    var op = store.get(id);
                    if (op == null || op.terminal()) return null;
                    if (!Objects.equals(op.getGatewayId(), event.getGatewayId())
                            || !Objects.equals(op.getTenantId(), event.getTenantId())
                            || !Objects.equals(op.getDeviceId(), event.getDeviceId()))
                        throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                    op.setState(STOPPING);
                    op.setMessage("设备已播放完毕");
                    if (op.getRecordTaskId() != null)
                        VideoRuntimeActor.run(op.getTenantId(), () -> {
                            recordTasks.recordTransferEnded(op.getTenantId(), op.getId());
                            return null;
                        });
                    cleanup(op);
                    if (!op.isCleanupRequired()) op.setState(STOPPED);
                    store.save(op);
                    return null;
                });
    }

    public void sipResult(VideoGatewayEvent event) {
        enabled();
        String id = event.getSessionId() != null ? event.getSessionId() : event.getRequestId();
        if (id == null) return;
        store.locked(
                id,
                () -> {
                    var op = store.get(id);
                    if (op == null) return null;
                    // 结束、失败只会让本会话收尾，设备中途重新注册（注册编号变化）也要放行，
                    // 否则平台收不到挂断确认、反复补发挂断；接受类回报仍须注册编号一致。
                    boolean closing =
                            event.getType() == VideoGatewayEvent.Type.SESSION_ENDED
                                    || event.getType() == VideoGatewayEvent.Type.SIP_FAILED;
                    if (!Objects.equals(op.getGatewayId(), event.getGatewayId())
                            || !Objects.equals(op.getTenantId(), event.getTenantId())
                            || !Objects.equals(op.getDeviceId(), event.getDeviceId())
                            || (!closing
                                    && !Objects.equals(
                                            op.getRegistrationId(), event.getRegistrationId())))
                        throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                    boolean awaitingDeviceStop = op.getRecordTaskId() != null
                            && op.isDownloadDeviceStopUnconfirmed()
                            && event.getType() == VideoGatewayEvent.Type.SESSION_ENDED;
                    if (op.terminal() && !op.isCleanupRequired() && !awaitingDeviceStop) return null;
                    if (event.getType() == VideoGatewayEvent.Type.SIP_FAILED) {
                        // 挂断失败回报交给定时任务继续清理，避免回报与挂断命令互相触发。
                        if (op.terminal() || op.getState() == STOPPING) return null;
                        log.info("[sipResult][会话{} 信令失败 状态码{} 原因{}]",
                                op.getId(), event.getStatusCode(), event.getReason());
                        fail(op, sipFailureMessage(event));
                    } else if (event.getType() == VideoGatewayEvent.Type.SESSION_ENDED) {
                        log.info("[sipResult][会话{} 设备侧会话结束 {}]", op.getId(), event.getReason());
                        op.setByeConfirmed(true);
                        op.setDownloadDeviceStopUnconfirmed(false);
                        if (!op.terminal()) op.setState(STOPPING);
                        cleanup(op);
                        if (!op.isCleanupRequired() && op.getState() == STOPPING)
                            op.setState(STOPPED);
                    } else if (event.getType() == VideoGatewayEvent.Type.SIP_ACCEPTED) {
                        if (op.getState() == STOPPING || op.terminal()) return null;
                        // 设备可能用自己的 SSRC 应答：校验开启时按设备值校正过滤，关闭时直接放开过滤。
                        if (op.media()
                                && event.getSsrc() != null
                                && !event.getSsrc().equals(op.getSsrc())) {
                            try {
                                media.updateSsrc(
                                        nodes.getMediaServer(op.getMediaServerId()),
                                        op.getStream(),
                                        op.isSsrcCheck() ? event.getSsrc() : "0");
                                op.setSsrc(event.getSsrc());
                            } catch (RuntimeException ex) {
                                fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_SIP_RESULT_MESSAGE_2);
                                store.save(op);
                                return null;
                            }
                        }
                        if (op.media() && "TCP-ACTIVE".equals(op.getStreamMode())) {
                            var device = devices.getDevice(op.getDeviceId());
                            if (!Objects.equals(device.getIp(), event.getRtpHost())
                                    || event.getRtpPort() == null
                                    || event.getRtpPort() < 1
                                    || event.getRtpPort() > 65535) {
                                fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_SIP_RESULT_MESSAGE_3);
                                store.save(op);
                                return null;
                            }
                            try {
                                media.connect(
                                        nodes.getMediaServer(op.getMediaServerId()),
                                        op.getStream(),
                                        event.getRtpHost(),
                                        event.getRtpPort());
                            } catch (RuntimeException ex) {
                                fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_SIP_RESULT_MESSAGE_4);
                                store.save(op);
                                return null;
                            }
                        }
                        // 对讲：设备应答里的收流地址是把平台音频发过去的唯一依据，先存下来。
                        if (op.getKind() == VideoOperation.Kind.TALK) {
                            if (event.getRtpHost() == null || event.getRtpPort() == null || event.getRtpPort() < 1 || event.getRtpPort() > 65535
                                    || !Objects.equals(devices.getDevice(op.getDeviceId()).getIp(), event.getRtpHost())) {
                                fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_SIP_RESULT_MESSAGE_5);
                                store.save(op);
                                return null;
                            }
                            op.setRemoteHost(event.getRtpHost());
                            op.setRemotePort(event.getRtpPort());
                            op.setRemoteUdp(!"TCP-ACTIVE".equals(op.getStreamMode())
                                    && !"TCP-PASSIVE".equals(op.getStreamMode()));
                            // AudioOut 的 200/SDP 确认收音频端口，不会向平台推流。
                            if (op.isAudioOutputTalk()) op.setMediaReady(true);
                        }
                        op.setSipReady(true);
                        if (op.media()) ready(op);
                        else if (op.getKind() == VideoOperation.Kind.PTZ
                                || op.getKind() == VideoOperation.Kind.DEVICE_CONTROL
                                || op.getKind() == VideoOperation.Kind.DEVICE_CONFIG) {
                            // 设备回 200 只表示已接收指令；是否执行看设备后续应答或实际状态。
                            op.setState(SUCCEEDED);
                            op.setMessage("设备已接收指令");
                            op.setRetainUntil(now() + 30000);
                        }
                    }
                    store.save(op);
                    return null;
                });
    }

    /** 离流状态未确认，回调入口可让媒体节点重试。 */
    public static final class MediaSourceProbeUnavailableException extends RuntimeException {
        private MediaSourceProbeUnavailableException(RuntimeException cause) {
            super("媒体节点流状态查询未确认", cause);
        }
    }

    /**
     * 媒体到流与离流回调。
     *
     * <p>到流才算媒体就绪；离流经媒体节点确认后，按失败收敛并释放资源。
     */
    public void mediaHook(
            String secret, Long nodeId, String app, String stream, boolean registered) {
        enabled();
        verifyHookSecret(secret);
        VideoOperation located = locate(app, stream);
        boolean sourceUnregistered = !registered && Objects.equals(stream, located.getStream());
        if (sourceUnregistered) {
            if (!Objects.equals(located.getMediaServerId(), nodeId)) throw exception(VIDEO_OPERATION_NOT_EXISTS);
            if (located.terminal() || located.getState() == STOPPING || !located.isMediaReady()) return;
            // 固定流名可复用；先在会话锁外确认当前 RTSP 来源确实已离流。
            boolean absent;
            try {
                absent = VideoRuntimeActor.run(located.getTenantId(),
                        () -> media.sourceAbsent(nodes.getMediaServer(nodeId), app, stream, "rtsp"));
            } catch (RuntimeException ex) {
                throw new MediaSourceProbeUnavailableException(ex);
            }
            if (!absent) return;
        }
        store.locked(
                located.getId(),
                () -> {
                    var op = store.get(located.getId());
                    if (op == null || !Objects.equals(op.getMediaServerId(), nodeId))
                        throw exception(VIDEO_OPERATION_NOT_EXISTS);
                    if (sourceUnregistered && !op.getId().equals(store.streamOwner(stream))) return null;
                    if (!Objects.equals(stream, op.getStream())) {
                        var child = op.getTranscode();
                        if (child == null || !Objects.equals(stream, child.getStream()))
                            throw exception(VIDEO_OPERATION_NOT_EXISTS);
                        child.setRegistered(registered);
                        if (child.getState() != STOPPING) child.setState(registered ? READY : FAILED);
                        child.setNextCheckAt(now() + 1000);
                        store.save(op);
                        return null;
                    }
                    if (registered && (op.terminal() || op.getState() == STOPPING))
                        throw exception(VIDEO_OPERATION_NOT_EXISTS);
                    return VideoRuntimeActor.run(
                            op.getTenantId(),
                            () -> {
                                nodes.getMediaServer(nodeId);
                                if (!op.terminal() && op.getState() != STOPPING) {
                                    if (registered) {
                                        op.setMediaReady(true);
                                        ready(op);
                                    } else fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_MEDIA_HOOK_MESSAGE);
                                    store.save(op);
                                }
                                return null;
                            });
                });
    }

    /**
     * 无人观看回调。
     *
     * <p>按需拉流开启时停止会话并让媒体节点关流，避免没人看还一直占着设备通道与带宽；
     * 关闭按需拉流则保持流继续，用于大屏轮询等场景。
     *
     * @return true 表示媒体节点可以关闭该流
     */
    public boolean noneReaderHook(String secret, Long nodeId, String app, String stream) {
        enabled();
        verifyHookSecret(secret);
        if (!properties.isStreamOnDemand()) return false;
        VideoOperation located = locate(app, stream);
        if (!Objects.equals(stream, located.getStream())) {
            return lockedOperation(located, () -> {
                var op = store.get(located.getId());
                if (op == null || !Objects.equals(nodeId, op.getMediaServerId()) || op.getTranscode() == null)
                    return false;
                if (hasTranscodeViewers(op)) return false;
                op.getTranscode().setState(STOPPING);
                op.getTranscode().setNextCheckAt(now());
                store.save(op);
                return true;
            });
        }
        // 下载、对讲、广播、收上级音频与第三方收流没有观看者，不能按无人观看回收。
        if (!located.closableOnNoneReader()) return false;
        return lockedOperation(
                located,
                () -> {
                    var op = store.get(located.getId());
                    if (op == null || !Objects.equals(op.getMediaServerId(), nodeId)) return false;
                    // 计划录像中的流即使无人观看也要继续，否则计划时段内录不到内容。
                    expireViewers(op);
                    store.save(op);
                    if (op.isPlanRecording() || op.holdsAlarmRecording() || op.isManualRecording() || hasCascadeConsumer(op.getId()) || hasViewers(op)
                            || op.getViewerIdleUntil() > now()) return false;
                    return VideoRuntimeActor.run(
                            op.getTenantId(),
                            () -> {
                                if (!op.terminal()) {
                                    log.info("[noneReader][会话{} 流{} 无人观看，自动停止]", op.getId(), op.getStream());
                                    op.setState(STOPPING);
                                    op.setMessage("无人观看已自动停止");
                                    cleanup(op);
                                    if (!op.isCleanupRequired()) op.setState(STOPPED);
                                    store.save(op);
                                }
                                return true;
                            });
                });
    }

    /** 级联使用者独立于浏览器读者，来源流不能被浏览器退出误停。 */
    private boolean hasCascadeConsumer(String sessionId) {
        return store.operations().stream()
                .anyMatch(candidate -> !candidate.terminal()
                        && Objects.equals(sessionId, candidate.getSourceSessionId()));
    }

    /** 系统任务结束后重新检查剩余使用权，无观看者的预览也进入宽限回收。 */
    public void releaseSystemUse(String sessionId) {
        var located = store.get(sessionId);
        if (located == null || located.getKind() != VideoOperation.Kind.PREVIEW) return;
        lockedOperation(located, () -> {
            var op = store.get(sessionId);
            if (op != null && !op.terminal() && !hasViewers(op) && !op.isPlanRecording() && !op.holdsAlarmRecording() && !op.isManualRecording()
                    && !hasCascadeConsumer(sessionId)) {
                op.setViewerIdleUntil(now() + properties.getViewerIdleSeconds() * 1000L);
                store.save(op);
            }
            return null;
        });
    }

    /** 预览准入与回收统一按通道、会话顺序加锁，系统持有权不能落在已被回收的代次。 */
    private <T> T lockedOperation(VideoOperation operation, java.util.function.Supplier<T> action) {
        if (operation.getKind() == VideoOperation.Kind.PREVIEW && operation.getChannelId() != null)
            return store.locked("preview-stream:" + operation.getTenantId() + ":" + operation.getChannelId(),
                    () -> store.locked(operation.getId(), action));
        return store.locked(operation.getId(), action);
    }

    /**
     * 发流停止回调。
     *
     * <p>平台往外发的流可能因为对端不可达、网络中断或媒体节点内部错误停掉，这条链路上没有任何信令
     * 会回到平台。不处理的话登记会一直停在「正在发送」：页面显示在推流，对端却什么都收不到。
     *
     * <p>媒体节点这一侧已经停了，所以这里不再让它停一次，只收敛登记并通知对端。
     * 级联推流由级联服务另行处理，它还要给上级发 BYE。
     *
     * @return 本次收敛的登记数
     */
    public int sendRtpStoppedHook(String secret, Long nodeId, String app, String stream) {
        enabled();
        verifyHookSecret(secret);
        if (stream == null || app == null) throw exception(INVALID_ARGUMENT);
        int handled = 0;
        for (var candidate : store.operations()) {
            if (!candidate.outboundSend()
                    || candidate.getKind() == VideoOperation.Kind.CASCADE_SEND
                    || candidate.terminal()
                    || !Objects.equals(candidate.getMediaServerId(), nodeId)
                    || !stream.equals(candidate.getMobileTalkStream() == null ? candidate.getStream() : candidate.getMobileTalkStream())
                    || !app.equals(candidate.getMobileTalkStream() == null ? sourceApp(candidate) : VideoMobileTalkService.MICROPHONE_APP)) continue;
            handled++;
            store.locked(
                    candidate.getId(),
                    () -> {
                        var op = store.get(candidate.getId());
                        if (op == null || op.terminal()) return null;
                        return VideoRuntimeActor.run(
                                op.getTenantId(),
                                () -> {
                                    // 媒体节点已经停发，清掉 SSRC，后续清理不再去停一次不存在的发送。
                                    op.setRemoteSsrc(null);
                                    op.setMessage("媒体节点已停止发送");
                                    if (op.media()) {
                                        // 对讲还占着收流端口，走标准清理把端口与信令一并收掉。
                                        op.setState(STOPPING);
                                        cleanup(op);
                                        if (!op.isCleanupRequired()) op.setState(STOPPED);
                                    } else {
                                        notifyDeviceStopped(op);
                                        op.setState(STOPPED);
                                        op.setRetainUntil(
                                                now() + properties.getRetentionSeconds() * 1000L);
                                    }
                                    store.save(op);
                                    return null;
                                });
                    });
        }
        return handled;
    }

    /** 语音广播停发后告诉设备一声，别让设备挂着一路收不到音频的会话。 */
    private void notifyDeviceStopped(VideoOperation op) {
        if (op.getKind() != VideoOperation.Kind.BROADCAST || op.getInviteId() == null) return;
        try {
            send(envelope(op, VideoSipCommand.Type.BROADCAST_STOP).setInviteId(op.getInviteId()));
        } catch (RuntimeException ex) {
            op.setMessage("媒体节点已停止发送，设备侧停止通知未发出");
            log.warn("[notifyDeviceStopped][停止通知发送失败，操作编号{}]", op.getId());
        }
    }

    /** 发流用的媒体应用名，未记录时按国标收流的默认应用。 */
    private String sourceApp(VideoOperation op) {
        return op.getSourceApp() == null ? "rtp" : op.getSourceApp();
    }

    /** RTP 收流超时回调：设备迟迟没有推流，按失败收敛并释放端口。 */
    public void rtpTimeoutHook(String secret, Long nodeId, String stream) {
        enabled();
        verifyHookSecret(secret);
        VideoOperation located = locate("rtp", stream);
        if (!Objects.equals(stream, located.getStream())) return;
        store.locked(
                located.getId(),
                () -> {
                    var op = store.get(located.getId());
                    if (op == null || !Objects.equals(op.getMediaServerId(), nodeId)) return null;
                    if (op.isAudioOutputTalk() && !op.terminal()) {
                        // 扬声器不推流；收流端口到期只释放占位，后续发音频仍沿协商端口。
                        op.setRtpClosed(true); store.save(op); return null;
                    }
                    return VideoRuntimeActor.run(
                            op.getTenantId(),
                            () -> {
                                // 收流端口超时可能晚于流注册；媒体节点仍有当前流时保留观看会话。
                                if (op.getState() == READY
                                        && !media.sourceAbsent(nodes.getMediaServer(nodeId), "rtp", stream)) {
                                    return null;
                                }
                                if (!op.terminal()) {
                                    fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RTP_TIMEOUT_HOOK_MESSAGE);
                                    store.save(op);
                                }
                                return null;
                            });
                });
    }

    /**
     * 录像完成回调。
     *
     * <p>校验回调密钥与节点归属后交给云录像服务入库；录像可能来自计划录像、下载或手动录像，
     * 索引的租户一律由流所属通道决定。
     */
    public void recordFinished(
            String secret, Long nodeId, String nodeCode, java.util.Map<String, Object> payload) {
        enabled();
        verifyHookSecret(secret);
        var node = nodes.getMediaServerByNodeCode(nodeCode);
        if (node == null || !Objects.equals(node.getId(), nodeId))
            throw exception(MEDIA_SERVER_NOT_EXISTS);
        records.recordFromHook(nodeCode, payload);
    }

    /** 媒体节点心跳：刷新在线状态；节点编码不认识时拒绝，避免任意来源写入节点状态。 */
    public void nodeKeepalive(String secret, String nodeCode) {
        enabled();
        verifyHookSecret(secret);
        var node = nodes.getMediaServerByNodeCode(nodeCode);
        if (node == null) throw exception(MEDIA_SERVER_NOT_EXISTS);
        nodes.markOnline(node.getId());
    }

    /** 按流名定位会话；流名不合法或没有对应会话时拒绝。 */
    private VideoOperation locate(String app, String stream) {
        if (!"rtp".equals(app) || stream == null || !stream.matches("[0-9A-Za-z_.-]{1,255}"))
            throw exception(INVALID_ARGUMENT);
        String owner = store.streamOwner(stream);
        VideoOperation op = owner == null ? null : store.get(owner);
        if (op == null) throw exception(VIDEO_OPERATION_NOT_EXISTS);
        if (!Objects.equals(stream, op.getStream()) && (op.getTranscode() == null
                || !Objects.equals(stream, op.getTranscode().getStream()))) throw exception(VIDEO_OPERATION_NOT_EXISTS);
        return op;
    }

    private void verifyHookSecret(String secret) {
        if (secret == null
                || !MessageDigest.isEqual(
                        properties.getHookSecret().getBytes(StandardCharsets.UTF_8),
                        secret.getBytes(StandardCharsets.UTF_8)))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
    }

    /**
     * 校验媒体回调的密钥与节点身份，返回该节点。
     *
     * <p>只认密钥和节点编码，不牵涉具体会话，供推流与拉流代理这类不属于国标会话的回调复用；
     * 节点编码对不上一律按未授权处理，避免别的节点冒名上报别人的流。
     */
    /**
     * 国标收流端口上的推流鉴权：只认本节点上仍在进行的会话自己申请的那一路流。
     *
     * <p>调用方须已校验回调密钥与节点（{@link #verifyHookNode}）。用同一次查询确定授权和媒体策略。
     *
     * @return 已授权会话类型，流或节点不匹配时返回 null
     */
    public VideoOperation.Kind gbPublishKind(Long nodeId, String stream) {
        enabled();
        try {
            VideoOperation op = locate("rtp", stream);
            if (Objects.equals(stream, op.getStream()) && !op.terminal()
                    && Objects.equals(op.getMediaServerId(), nodeId)) {
                return op.getKind();
            }
        } catch (RuntimeException ex) {
            return null;
        }
        return null;
    }

    /** 已认证的本节点国标实时点播按 WVP 开关录制，回放、下载和转码各自保留原策略。 */
    public boolean recordSipOnPublish(Long nodeId, String stream) {
        if (!properties.isRecordSip()) {
            return false;
        }
        var operation = locate("rtp", stream);
        return operation.getKind() == VideoOperation.Kind.PREVIEW
                && Objects.equals(operation.getMediaServerId(), nodeId)
                && Objects.equals(operation.getStream(), stream) && !operation.terminal();
    }

    /** 外层已核验节点身份；仅持久登记的本代次设备下载在首包前要求 MP4 录制。 */
    public boolean recordDownloadOnPublish(Long nodeId, String stream) {
        if (!properties.isRecordTasksEnabled()) return false;
        var located = locate("rtp", stream);
        if (located.getRecordTaskId() == null) return false;
        if (!properties.getRecordTaskRecordingVerifiedNodes().contains(nodeId))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        var task = recordTasks.sourceForRecordHook(nodeId, "rtp", stream);
        if (task == null || !Objects.equals(task.getId(), located.getRecordTaskId())
                || !Objects.equals(task.getTenantId(), located.getTenantId())
                || !Objects.equals(task.getOperationId(), located.getId())
                || !Objects.equals(task.getGeneration(), located.getId())
                || !Boolean.TRUE.equals(task.getRecordingRequested())
                || Boolean.TRUE.equals(task.getCancelRequested())) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        return store.locked(located.getId(), () -> {
            var current = store.get(located.getId());
            if (current == null || current.terminal() || current.getState() == STOPPING
                    || current.getKind() != VideoOperation.Kind.DOWNLOAD
                    || !Objects.equals(current.getMediaServerId(), nodeId)
                    || !Objects.equals(current.getStream(), stream)) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            current.setDownloadRecordingRequested(true);
            store.save(current);
            return true;
        });
    }

    public VideoMediaServerDO verifyHookNode(String secret, Long nodeId, String nodeCode) {
        enabled();
        verifyHookSecret(secret);
        VideoMediaServerDO node = nodes.getMediaServer(nodeId);
        if (nodeCode != null && !Objects.equals(node.getNodeCode(), nodeCode))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        return node;
    }

    /** 流名当前是否仍归某个会话；调用方须已校验回调密钥。 */
    public boolean hasStreamOwner(String stream) {
        return stream != null && store.streamOwner(stream) != null;
    }

    public void validateHook(
            String secret, Long nodeId, String app, String stream, String nodeCode) {
        enabled();
        verifyHookSecret(secret);
        var op = locate(app, stream);
        if (!Objects.equals(op.getMediaServerId(), nodeId))
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        VideoRuntimeActor.run(
                op.getTenantId(),
                () -> {
                    if (!Objects.equals(nodes.getMediaServer(nodeId).getNodeCode(), nodeCode))
                        throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                    return null;
                });
    }

    public void authorizePlay(String secret, Long nodeId, String app, String stream, String token) {
        enabled();
        verifyHookSecret(secret);
        try {
            var jwt = cn.hutool.jwt.JWTUtil.parseToken(token);
            if ("iot-video-transcode".equals(jwt.getPayload("aud"))) {
                authorizeTranscode(nodeId, app, stream, token, false);
                return;
            }
            String owner = store.streamOwner(stream);
            var op = owner == null ? null : store.get(owner);
            Long expires = jwt.getPayloads().getLong("exp");
            long now = java.time.Instant.now().getEpochSecond();
            if (!"HS256".equals(jwt.getHeader("alg"))
                    || !cn.hutool.jwt.JWTUtil.verify(
                            token, properties.getHookSecret().getBytes(StandardCharsets.UTF_8))
                    || !"iot-video-play".equals(jwt.getPayload("aud"))
                    || op == null
                    || !op.getId().equals(jwt.getPayload("sub"))
                    || expires == null
                    || expires <= now
                    || expires > now + properties.getPlayTokenSeconds()
                    || op.getState() != READY
                    || op.getDeadline() <= System.currentTimeMillis()
                    || !"rtp".equals(app)
                    || !Objects.equals(nodeId, op.getMediaServerId())
                    || !Objects.equals(op.getTenantId(), jwt.getPayloads().getLong("tenant")))
                throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            Object viewerId = jwt.getPayload("viewer");
            if (viewerId != null) {
                var lease = op.getViewers().get(viewerId.toString());
                if (lease == null || !activeViewer(lease) || lease.getUserId() == null)
                    throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                String operationId = op.getId();
                Long tenantId = jwt.getPayloads().getLong("tenant");
                Long userId = lease.getUserId();
                // 匿名媒体回调按已签名租户和服务端租约身份复核，不补登录态或默认管理员。
                com.mlr.module.iot.framework.tenant.IotTenantUtils.executeAndUnwrap(tenantId, () -> {
                    enabled();
                    if (!viewerHasPermission(op,lease))
                        throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                    var channel = channelMapper.selectById(op.getChannelId());
                    if (channel == null || Boolean.TRUE.equals(channel.getDeleted())
                            || !Objects.equals(tenantId, channel.getTenantId())
                            || !Objects.equals(op.getDeviceId(), channel.getDeviceId()))
                        throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                    // 权限查询不占会话锁；查询期间退出、到期或换代，必须按最新状态拒绝。
                    return store.locked(operationId, () -> {
                        var current = store.get(operationId);
                        var currentLease = current == null ? null : current.getViewers().get(viewerId.toString());
                        if (current == null || current.getState() != READY
                                || current.getDeadline() <= now()
                                || expires <= java.time.Instant.now().getEpochSecond()
                                || !Objects.equals(operationId, store.streamOwner(stream))
                                || !Objects.equals(stream, current.getStream())
                                || !Objects.equals(nodeId, current.getMediaServerId())
                                || !Objects.equals(tenantId, current.getTenantId())
                                || !Objects.equals(channel.getId(), current.getChannelId())
                                || !Objects.equals(channel.getDeviceId(), current.getDeviceId())
                                || currentLease == null || !activeViewer(currentLease)
                                || !Objects.equals(lease.getWarehouseFenceDeptId(),
                                        currentLease.getWarehouseFenceDeptId())
                                || !Objects.equals(userId, currentLease.getUserId()))
                            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                        return null;
                    });
                });
            } else {
                authorizePurposePlay(jwt, op, nodeId, stream, expires);
            }
        } catch (RuntimeException ex) {
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        }
    }

    /** 无观看租约的回放、对讲和内部截图使用明确用途，不能从匿名回调登录态推断身份。 */
    private void authorizePurposePlay(cn.hutool.jwt.JWT jwt, VideoOperation op,
                                      Long nodeId, String stream, long expires) {
        String purpose = jwt.getPayloads().getStr("purpose");
        Long userId = jwt.getPayloads().getLong("user"), tenantId = jwt.getPayloads().getLong("tenant");
        Long channelId = jwt.getPayloads().getLong("channel"), deviceId = jwt.getPayloads().getLong("device");
        String operationId = op.getId();
        VideoOperation.Kind kind = op.getKind();
        if (!Objects.equals(nodeId, jwt.getPayloads().getLong("node"))
                || !Objects.equals(channelId, op.getChannelId()) || !Objects.equals(deviceId, op.getDeviceId())
                || !Objects.equals(kind.name(), jwt.getPayload("kind")))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        boolean browser = "browser".equals(purpose);
        if (browser) {
            if (userId == null || userId <= 0) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        } else if (!"snapshot".equals(purpose) || userId != null || kind != VideoOperation.Kind.PREVIEW) {
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        }
        com.mlr.module.iot.framework.tenant.IotTenantUtils.executeAndUnwrap(tenantId, () -> {
            enabled();
            if (browser && !Boolean.TRUE.equals(permissions.hasAnyPermissions(
                    userId, browserPlaybackPermission(kind)).getCheckedData()))
                throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            currentPlaybackChannel(tenantId, channelId, deviceId);
            // 权限与资源查询不占会话锁，查询后必须重查停止、到期和媒体代次。
            return store.locked(operationId, () -> {
                var current = store.get(operationId);
                if (current == null || current.getState() != READY || current.getDeadline() <= now()
                        || expires <= java.time.Instant.now().getEpochSecond()
                        || !Objects.equals(operationId, store.streamOwner(stream))
                        || !Objects.equals(stream, current.getStream()) || current.getKind() != kind
                        || !Objects.equals(nodeId, current.getMediaServerId())
                        || !Objects.equals(tenantId, current.getTenantId())
                        || !Objects.equals(channelId, current.getChannelId())
                        || !Objects.equals(deviceId, current.getDeviceId()))
                    throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                return null;
            });
        });
    }

    public String requiredPermission(String id) {
        var op = owned(id);
        return switch (op.getKind()) {
            case PREVIEW -> "iot:video-channel:preview";
            case PLAYBACK -> "iot:video-channel:playback";
            case DOWNLOAD -> "iot:video-channel:download";
            case CATALOG -> "iot:video-device:sync";
            case PTZ -> "iot:video-channel:ptz";
            case RECORD_QUERY -> "iot:video-channel:record-query";
            case DEVICE_INFO, DEVICE_STATUS, CONFIG_DOWNLOAD -> "iot:video-device:query-device";
            case PRESET_QUERY -> "iot:video-channel:ptz";
            case DEVICE_CONTROL -> "iot:video-device:control";
            // 级联推流由上级平台驱动，页面要看要停都按级联管理权限判定。
            case CASCADE_SEND -> "iot:video-platform:update";
            case BROADCAST -> "iot:video-channel:broadcast";
            case DEVICE_CONFIG -> "iot:video-device:control";
            case ALARM_QUERY -> "iot:video-device:query-device";
            case TALK -> "iot:video-channel:broadcast";
            case CASCADE_RECEIVE -> "iot:video-platform:update";
            case THIRD_PARTY, THIRD_PARTY_SEND -> "iot:video-channel:preview";
            case POSITION_QUERY -> "iot:video-position:query";
        };
    }

    /** 将网关事件转换为可公开的阶段原因；有最终响应时保留 SIP 状态码，其他私有诊断文本不进入页面。 */
    private static String sipFailureMessage(VideoGatewayEvent event) {
        Integer status = event.getStatusCode();
        if (status != null && status >= 300 && status <= 699) {
            return "设备返回 SIP " + status + "，信令请求未成功";
        }
        // 历史网关仅以固定原因标记本地等待超时，不能把所有无状态码事件当作超时。
        if (status == null && "设备信令响应超时".equals(event.getReason())) {
            return "等待设备信令响应超时";
        }
        return com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_SIP_RESULT_MESSAGE;
    }

    /** 在会话锁内由分钟调度或最后一个就绪回调触发，避免冷启动漏录第一分钟或重复开启手动录像。 */
    private void startReadyPlanRecording(VideoOperation op) {
        if (op.getState() != READY) return;
        // 多次告警只延长结束时间。已有手动或计划录像时不再向媒体节点开第二路。
        if (op.getPendingAlarmSeconds() > 0) {
            op.setAlarmRecordingUntil(Math.max(op.getAlarmRecordingUntil(), now() + op.getPendingAlarmSeconds() * 1000L));
            op.setPendingAlarmSeconds(0);
        }
        if ((!op.isPlanRecording() && !op.holdsAlarmRecording()) || op.isRecording()) return;
        try {
            media.startRecord(nodes.getMediaServer(op.getMediaServerId()), "rtp", op.getStream(),
                    properties.getRecordSliceSeconds());
            op.setRecording(true);
        } catch (RuntimeException ex) {
            // 保留计划持有权，媒体暂不可用时不打断正在观看的用户。
            log.warn("[startPlanRecording][通道{}开启录像失败，原因{}]", op.getChannelId(), ex.getClass().getSimpleName());
        }
    }

    private void ready(VideoOperation op) {
        if (op.getState() != STARTING || !op.isSipReady() || !op.isMediaReady()) return;
        var node = nodes.getMediaServer(op.getMediaServerId());
        if (op.getRecordTaskId() != null) {
            try {
                if (!media.isRecording(node, "rtp", op.getStream())) throw exception(VIDEO_MEDIA_FAILED);
                op.setRecording(true);
            } catch (RuntimeException ex) {
                fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_READY_MESSAGE);
                return;
            }
        }
        op.setState(READY);
        op.setReadyAt(now());
        startReadyPlanRecording(op);
        // 就绪后不再用「操作超时」限制会话；是否停流由观看者、无人观看回收与显式停止决定。
        op.setDeadline(
                properties.getMaxSessionSeconds() > 0
                        ? now() + properties.getMaxSessionSeconds() * 1000L
                        : Long.MAX_VALUE);
        op.setPlayUrls(op.isAudioOutputTalk() ? Map.of() : playUrls(node, "rtp", op.getStream()));
        log.info("[ready][会话{} 流{} 已就绪]", op.getId(), op.getStream());
    }

    /**
     * 生成全协议播放地址。
     *
     * <p>页面与移动端按自身环境挑选协议：HTTPS 页面必须用加密地址，浏览器低延迟播放用 WebRTC，
     * 内网客户端可能直接用 RTSP/RTMP。节点没有配置对应端口的协议不生成地址，不给出打不开的链接。
     */
    /**
     * 媒体节点上一路流的全部播放地址。
     *
     * <p>国标流固定在 rtp 应用下；推流与拉流代理各自带应用名，两类流的地址由同一套端口配置拼出，
     * 页面不必区分来源。
     */
    public Map<String, String> playUrls(VideoMediaServerDO node, String app, String stream) {
        Map<String, String> urls = new LinkedHashMap<>();
        Integer http = node.getHttpPort();
        Integer https = node.getHttpsPort();
        if (http != null) {
            urls.put("flv", url(node, "http", http, app, stream + ".live.flv"));
            urls.put("fmp4", url(node, "http", http, app, stream + ".live.mp4"));
            urls.put("hls", url(node, "http", http, app, stream + "/hls.m3u8"));
            urls.put("ts", url(node, "http", http, app, stream + ".live.ts"));
        }
        Integer wsPort = node.getWsFlvPort() == null ? http : node.getWsFlvPort();
        if (wsPort != null) {
            urls.put("ws_flv", url(node, "ws", wsPort, app, stream + ".live.flv"));
            urls.put("ws_fmp4", url(node, "ws", wsPort, app, stream + ".live.mp4"));
        }
        if (https != null) {
            urls.put("https_flv", url(node, "https", https, app, stream + ".live.flv"));
            urls.put("https_fmp4", url(node, "https", https, app, stream + ".live.mp4"));
            urls.put("https_hls", url(node, "https", https, app, stream + "/hls.m3u8"));
        }
        Integer wssPort = node.getWssFlvPort() == null ? https : node.getWssFlvPort();
        if (wssPort != null) {
            urls.put("wss_flv", url(node, "wss", wssPort, app, stream + ".live.flv"));
            urls.put("wss_fmp4", url(node, "wss", wssPort, app, stream + ".live.mp4"));
        }
        if (node.getRtspPort() != null)
            urls.put("rtsp", url(node, "rtsp", node.getRtspPort(), app, stream));
        if (node.getRtspsPort() != null)
            urls.put("rtsps", url(node, "rtsps", node.getRtspsPort(), app, stream));
        if (node.getRtmpPort() != null)
            urls.put("rtmp", url(node, "rtmp", node.getRtmpPort(), app, stream));
        if (node.getRtmpsPort() != null)
            urls.put("rtmps", url(node, "rtmps", node.getRtmpsPort(), app, stream));
        Integer rtc = node.getRtcPort();
        if (rtc != null) urls.put("rtc", webrtcUrl(node, "http", rtc, app, stream));
        Integer rtcs = node.getRtcsPort();
        if (rtcs != null) urls.put("rtcs", webrtcUrl(node, "https", rtcs, app, stream));
        return urls;
    }

    private String url(
            VideoMediaServerDO node, String scheme, int port, String app, String file) {
        return UriComponentsBuilder.newInstance()
                .scheme(scheme)
                .host(node.getStreamHost())
                .port(port)
                .path("/" + app + "/" + file)
                .build()
                .toUriString();
    }

    /**
     * 给播放地址附上播放令牌。
     *
     * <p>WebRTC 地址本身带 {@code ?app=&stream=&type=play}，再拼 {@code ?token=} 会得到两个问号，
     * 节点解析不出参数；已有查询串时用 {@code &} 连接。
     */
    public static String withToken(String url, String token) {
        return url + (url.indexOf('?') >= 0 ? "&" : "?") + "token=" + token;
    }

    private String webrtcUrl(
            VideoMediaServerDO node, String scheme, int port, String app, String stream) {
        return UriComponentsBuilder.newInstance()
                .scheme(scheme)
                .host(node.getStreamHost())
                .port(port)
                .path("/index/api/webrtc")
                .queryParam("app", app)
                .queryParam("stream", stream)
                .queryParam("type", "play")
                .build()
                .toUriString();
    }

    private void fail(VideoOperation op, String reason) {
        log.info("[fail][会话{} {} 流{} 失败：{}]", op.getId(), op.getKind(), op.getStream(), reason);
        op.setState(FAILED);
        if (op.getKind() == VideoOperation.Kind.PTZ) op.setRetainUntil(now() + 30000);
        op.setMessage(reason);
        op.setPlayUrls(Map.of());
        if (op.getRecordTaskId() != null)
            recordTasks.markFailed(op.getTenantId(), op.getId(), com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_FAIL_MESSAGE);
        if (op.media()) cleanup(op);
    }

    /**
     * 停止本平台向外发出的流。
     *
     * <p>级联推流与语音广播是平台主动往对端发；这类操作收敛时必须让媒体节点停发，
     * 否则对端已经结束、登记已经消失，媒体节点还在一直发。停不掉就如实写进登记，不当作已经停了。
     */
    private void stopOutboundSend(VideoOperation op) {
        boolean microphone = op.getMobileTalkStream() != null;
        boolean outbound =
                op.getKind() == VideoOperation.Kind.CASCADE_SEND
                        || op.getKind() == VideoOperation.Kind.BROADCAST || microphone;
        if (!outbound
                || op.getRemoteSsrc() == null
                || op.getMediaServerId() == null
                || op.getStream() == null) return;
        try {
            media.stopSendRtp(
                    nodes.getMediaServer(op.getMediaServerId()),
                    microphone ? VideoMobileTalkService.MICROPHONE_APP : op.getSourceApp() == null ? "rtp" : op.getSourceApp(),
                    microphone ? op.getMobileTalkStream() : op.getStream(),
                    op.getRemoteSsrc());
            op.setRemoteSsrc(null);
        } catch (RuntimeException ex) {
            if (microphone) {
                try {
                    if (media.sourceAbsent(nodes.getMediaServer(op.getMediaServerId()), VideoMobileTalkService.MICROPHONE_APP, op.getMobileTalkStream())) {
                        op.setRemoteSsrc(null);
                        return;
                    }
                } catch (RuntimeException ignored) { /* 未核到节点状态，继续保留清理意图。 */ }
            }
            op.setMessage(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_STOP_OUTBOUND_SEND_MESSAGE);
            log.warn("[stopOutboundSend][停止发流失败，操作编号{}]", op.getId());
        }
    }

    private void cleanup(VideoOperation op) {
        if (op.getCameraAudioSessionId() != null) {
            stopOutboundSend(op);
            try { cameraAudio.stop(op); op.setCameraAudioSessionId(null); }
            catch (RuntimeException ex) { log.warn("[cleanup][设备音频关闭未确认，会话{}]", op.getId()); }
        }
        if (op.getMobileTalkStream() != null && !op.isMobileTalkClosed()) {
            stopOutboundSend(op);
            try {
                var microphoneNode = nodes.getMediaServer(op.getMediaServerId());
                try {
                    media.closeStream(microphoneNode, VideoMobileTalkService.MICROPHONE_APP, op.getMobileTalkStream());
                } catch (RuntimeException ex) {
                    if (!media.sourceAbsent(microphoneNode, VideoMobileTalkService.MICROPHONE_APP, op.getMobileTalkStream())) throw ex;
                }
                if (op.getRemoteSsrc() == null) op.setMobileTalkClosed(true);
            } catch (RuntimeException ex) { log.warn("[cleanup][APP麦克风关闭未确认，会话{}]", op.getId()); }
        }
        if (op.getTranscode() != null) {
            op.getTranscode().setState(STOPPING);
            op.getTranscode().setNextCheckAt(now());
        }
        if (op.getCleanupDeadline() == 0) op.setCleanupDeadline(now() + 120000);
        if (op.getRecordTaskId() != null && op.isDownloadRecordingRequested()
                && !op.isDownloadRecordingStopped()) {
            try {
                // 已知尚未开收流端口时不存在录制；其余情况必须确认停止，失败保留清理意图。
                if (op.isRtpRequested()) {
                    var recordingNode = nodes.getMediaServer(op.getMediaServerId());
                    try {
                        media.stopRecord(recordingNode, "rtp", op.getStream());
                    } catch (RuntimeException ex) {
                        if (!media.recordingSourceAbsent(recordingNode, "rtp", op.getStream())) throw ex;
                    }
                }
                op.setDownloadRecordingStopped(true);
                recordTasks.markRecordingStopped(op.getTenantId(), op.getId());
            } catch (RuntimeException ex) {
                op.setMessage("下载录制停止未确认，保留资源等待重试");
            }
        }
        // 收上级音频与第三方收流不挂在设备上，没有设备就没有要停的信令。
        var binding = op.getDeviceId() == null ? null : store.binding(op.getDeviceId());
        if (!op.isInviteSent()
                || binding == null
                || binding.expiresAt() <= now()
                || !Objects.equals(binding.registrationId(), op.getRegistrationId()))
            {
                if (op.getRecordTaskId() != null && op.isInviteSent() && !op.isByeConfirmed())
                    op.setDownloadDeviceStopUnconfirmed(true);
                op.setByeConfirmed(true);
            }
        if (now() >= op.getCleanupDeadline() && !op.isByeConfirmed()) {
            if (op.getRecordTaskId() != null) op.setDownloadDeviceStopUnconfirmed(true);
            op.setByeConfirmed(true);
            op.setMessage("媒体资源已释放，设备停止未确认");
        }
        if (!op.isByeConfirmed()) {
            try {
                publish(
                        command(op, VideoSipCommand.Type.BYE)
                                .setRequestId(UUID.randomUUID().toString().replace("-", "")));
            } catch (RuntimeException ex) {
                log.warn("[cleanup][停止信令发送失败，操作编号{}]", op.getId());
            }
        }
        if (!op.isRtpRequested()) op.setRtpClosed(true);
        if (!op.isRtpClosed()) {
            try {
                media.close(nodes.getMediaServer(op.getMediaServerId()), op.getStream());
                op.setRtpClosed(true);
            } catch (RuntimeException ex) {
                log.warn("[cleanup][媒体资源关闭失败，操作编号{}]", op.getId());
            }
        }
        op.setCleanupRequired(!op.isByeConfirmed() || !op.isRtpClosed() || op.getTranscode() != null || op.getCameraAudioSessionId() != null
                || op.getMobileTalkStream() != null && !op.isMobileTalkClosed()
                || op.getRecordTaskId() != null && !op.isDownloadRecordingStopped());
        op.setPlayUrls(Map.of());
        op.setRetainUntil(now() + properties.getRetentionSeconds() * 1000L);
        if (op.isCleanupRequired()) return;
        if (op.getState() == STOPPING) op.setState(STOPPED);
        // 持久化停流结果和释放流名一起完成，避免旧会话重试关闭新流。
        if (op.getStream() != null) store.saveAndReleaseStream(op);
        if (op.getRecordTaskId() != null && !op.isDownloadDeviceStopUnconfirmed())
            recordTasks.recordReleased(op.getTenantId(), op.getId());
    }

    /**
     * 媒体节点掉线巡检。
     *
     * <p>节点心跳超时即判掉线，并把该节点上未终结的会话按失败收敛：节点已经不可用时，
     * 会话继续挂着只会让页面显示“正在播放”而实际无流。
     */
    @Scheduled(fixedDelay = 15000, scheduler = "videoRuntimeScheduler")
    public void checkNodes() {
        if (!properties.isEnabled()) return;
        java.util.List<Long> offline;
        try {
            offline =
                    com.mlr.module.iot.framework.tenant.IotTenantUtils.executeIgnoreAndUnwrap(
                            () ->
                                    nodes.markExpiredOffline(
                                            properties.getNodeHeartbeatTolerance(),
                                            properties.getNodeHeartbeatIntervalSeconds()));
        } catch (RuntimeException ex) {
            log.warn("[checkNodes][媒体节点状态巡检失败]");
            return;
        }
        if (offline.isEmpty()) return;
        for (var candidate : store.operations()) {
            if (candidate.terminal() || !offline.contains(candidate.getMediaServerId())) continue;
            try {
                lockedOperation(
                        candidate,
                        () -> {
                            var op = store.get(candidate.getId());
                            if (op == null || op.terminal()) return null;
                            return VideoRuntimeActor.run(
                                    op.getTenantId(),
                                    () -> {
                                        fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_CHECK_NODES_MESSAGE);
                                        store.save(op);
                                        return null;
                                    });
                        });
            } catch (RuntimeException ex) {
                log.warn("[checkNodes][离线节点会话收敛失败，操作编号{}]", candidate.getId());
            }
        }
    }

    @Scheduled(fixedDelay = 1000, scheduler = "videoRuntimeScheduler")
    public void sweep() {
        if (!properties.isEnabled()) return;
        for (var candidate : store.dueOperations(now(), 128)) {
            if (candidate.getTranscode() == null || candidate.getTranscode().getNextCheckAt() > now()) continue;
            try { reconcileTranscode(candidate.getId()); }
            catch (RuntimeException ex) { log.warn("[transcode][派生资源巡检失败，会话{}]", candidate.getId()); }
        }
        store.reconcileSchedule(128);
        for (var candidate : store.dueOperations(now(), 128)) {
            try {
                lockedOperation(
                        candidate,
                        () -> {
                            var op = store.get(candidate.getId());
                            if (op == null) return null;
                            if (op.nextSweepAt() > now()) return null;
                            return VideoRuntimeActor.run(
                                    op.getTenantId(),
                                    () -> {
                                        expireAlarmRecording(op);
                                        expireViewers(op);
                                        op.getViewers().values().removeIf(lease -> !"ACTIVE".equals(lease.getState())
                                                && lease.getRetainUntil() > 0 && lease.getRetainUntil() <= now());
                                        if (!op.terminal() && op.getState() != STOPPING
                                                && op.getViewerIdleUntil() > 0 && op.getViewerIdleUntil() <= now()
                                                && !hasViewers(op) && !op.isPlanRecording() && !op.holdsAlarmRecording() && !op.isManualRecording()
                                                && !hasCascadeConsumer(op.getId()) && properties.isStreamOnDemand()) {
                                            op.setState(STOPPING);
                                            cleanup(op);
                                            if (!op.isCleanupRequired()) op.setState(STOPPED);
                                        }
                                        // 系统仍持有时延后空闲检查，避免过期宽限使同一会话每秒重复保存。
                                        if (!op.terminal() && op.getViewerIdleUntil() > 0
                                                && op.getViewerIdleUntil() <= now())
                                            op.setViewerIdleUntil(now() + 15000);
                                        if (!op.terminal() && op.getMobileTalkUserId() != null && op.getMobileTalkExpiresAt() <= now()) {
                                            op.setState(STOPPING);
                                            cleanup(op);
                                            if (!op.isCleanupRequired()) op.setState(STOPPED);
                                        }
                                        if (!op.terminal() && op.getDeadline() <= now()) {
                                            stopOutboundSend(op);
                                            fail(op, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_SWEEP_MESSAGE);
                                        }
                                        else if (op.isCleanupRequired()
                                                && (op.terminal() || op.getState() == STOPPING)) {
                                            cleanup(op);
                                            if (!op.isCleanupRequired()
                                                    && op.getState() == STOPPING)
                                                op.setState(STOPPED);
                                        }
                                        if (op.terminal()
                                                && op.getTranscode() == null
                                                && !op.isCleanupRequired()
                                                && op.getRetainUntil() < now())
                                            store.remove(op.getId());
                                        else store.save(op);
                                        return null;
                                    });
                        });
            } catch (RuntimeException ex) {
                log.warn("[sweep][视频操作清理失败，操作编号{}]", candidate.getId());
            }
        }
    }

    /** 认领后只核验本任务固定来源或处理明确取消；恢复绝不重新提交取流和助手任务。 */
    public com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskDO reconcileDownloadTask(
            com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskDO task) {
        enabled();
        if (!properties.isRecordTasksEnabled()
                || !Objects.equals(task.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        task.setNextAttemptAt(java.time.LocalDateTime.now().plusSeconds(30));
        if ("CLOUD_PACK".equals(task.getKind())) {
            // 本批未开放助手提交；受理意图尚未执行时可明确取消并释放输入。
            if (Boolean.TRUE.equals(task.getCancelRequested()) && "ACCEPTED".equals(task.getState())) {
                task.setState("CANCELLED"); task.setFinishedAt(java.time.LocalDateTime.now());
                task.setCleanupRequired(false);
            } else task.setErrorCode(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RECONCILE_DOWNLOAD_TASK_MESSAGE);
            return task;
        }
        if (!"DEVICE_DOWNLOAD".equals(task.getKind()) || task.getOperationId() == null)
            throw exception(INVALID_ARGUMENT);
        return store.locked(task.getOperationId(), () -> {
            var op = store.get(task.getOperationId());
            if (op == null) {
                if ("ACCEPTED".equals(task.getState()) && !Boolean.TRUE.equals(task.getRecordingRequested())) {
                    task.setState("FAILED"); task.setFinishedAt(java.time.LocalDateTime.now());
                    task.setCleanupRequired(false); task.setErrorCode(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RECONCILE_DOWNLOAD_TASK_MESSAGE_2);
                } else if (!Set.of("SUCCEEDED", "FAILED", "CANCELLED", "PARTIAL", "FINALIZING").contains(task.getState())) {
                    task.setState("SUBMISSION_UNKNOWN"); task.setCleanupRequired(true);
                    task.setErrorCode(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RECONCILE_DOWNLOAD_TASK_MESSAGE_3);
                } else if ("FINALIZING".equals(task.getState())) task.setErrorCode(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_RECONCILE_DOWNLOAD_TASK_MESSAGE_4);
                return task;
            }
            if (op.getKind() != VideoOperation.Kind.DOWNLOAD
                    || !Objects.equals(task.getId(), op.getRecordTaskId())
                    || !Objects.equals(task.getTenantId(), op.getTenantId())
                    || !Objects.equals(task.getMediaServerId(), op.getMediaServerId())
                    || !Objects.equals(task.getStream(), op.getStream())
                    || !Objects.equals(task.getGeneration(), op.getId()) || !"rtp".equals(task.getApp()))
                throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            if (Boolean.TRUE.equals(task.getCancelRequested()) && !op.terminal()) op.setState(STOPPING);
            if (op.terminal() || op.getState() == STOPPING) {
                if (op.isCleanupRequired()) cleanup(op);
                if (!op.isCleanupRequired() && op.getState() == STOPPING) op.setState(STOPPED);
                task.setCleanupRequired(op.isCleanupRequired() || op.isDownloadDeviceStopUnconfirmed());
                if (op.isDownloadRecordingStopped() && task.getRecordingStoppedAt() == null)
                    task.setRecordingStoppedAt(java.time.LocalDateTime.now());
                if (Boolean.TRUE.equals(task.getCancelRequested()) && !Boolean.TRUE.equals(task.getCleanupRequired())
                        && !Set.of("FAILED", "SUCCEEDED", "CANCELLED", "PARTIAL").contains(task.getState())) {
                    task.setState("CANCELLED"); task.setFinishedAt(java.time.LocalDateTime.now());
                } else if (op.getState() == FAILED && !Set.of("FAILED", "SUCCEEDED", "CANCELLED", "PARTIAL", "SUBMISSION_UNKNOWN").contains(task.getState())) {
                    task.setState("FAILED"); task.setFinishedAt(java.time.LocalDateTime.now());
                    task.setErrorCode(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RUNTIME_SERVICE_FAIL_MESSAGE);
                }
            } else if (op.getState() == READY) {
                // 媒体存在且实际录制才恢复接收中，不能据 READY 判定文件完成。
                if (!media.isRecording(nodes.getMediaServer(op.getMediaServerId()), "rtp", op.getStream()))
                    throw exception(VIDEO_MEDIA_FAILED);
                if (Set.of("STARTING", "SUBMISSION_UNKNOWN").contains(task.getState())) task.setState("RECEIVING");
                task.setRecordingRequested(true); task.setCleanupRequired(true);
            }
            store.save(op);
            return task;
        });
    }

    private VideoSipCommand command(VideoOperation op, VideoSipCommand.Type type) {
        return new VideoSipCommand()
                .setRequestId(op.getId())
                .setSessionId(op.media() ? op.getId() : null)
                .setGatewayId(op.getGatewayId())
                .setTenantId(op.getTenantId())
                .setDeviceId(op.getDeviceId())
                .setGbDeviceId(op.getGbDeviceId())
                .setChannelGbId(op.getGbChannelId())
                .setType(type);
    }

    private void publish(VideoSipCommand cmd) {
        bus.post(VideoGatewayTokenUtils.commandTopic(cmd.getGatewayId()), cmd);
    }

    private void times(VideoSipCommand cmd, VideoRuntimeReqVO req) {
        if (req.getStartTime() != null) cmd.setStartTime(req.getStartTime().toString());
        if (req.getEndTime() != null) cmd.setEndTime(req.getEndTime().toString());
    }

    private void validateTime(VideoRuntimeReqVO req) {
        if (req.getStartTime() == null
                || req.getEndTime() == null
                || !req.getEndTime().isAfter(req.getStartTime())
                || java.time.Duration.between(req.getStartTime(), req.getEndTime())
                                .compareTo(java.time.Duration.ofDays(7))
                        > 0) throw exception(INVALID_ARGUMENT);
    }

    static String ptzCode(String command, Integer speed) {
        if (command == null || speed == null || speed < 0 || speed > 255)
            throw exception(INVALID_ARGUMENT);
        int code =
                switch (command) {
                    case "STOP" -> 0;
                    case "RIGHT" -> 1;
                    case "LEFT" -> 2;
                    case "DOWN" -> 4;
                    case "UP" -> 8;
                    case "DOWN_RIGHT" -> 5;
                    case "DOWN_LEFT" -> 6;
                    case "UP_RIGHT" -> 9;
                    case "UP_LEFT" -> 10;
                    case "ZOOM_IN" -> 16;
                    case "ZOOM_OUT" -> 32;
                    default -> throw exception(INVALID_ARGUMENT);
                };
        int horizontal = (code & 3) != 0 ? speed : 0,
                vertical = (code & 12) != 0 ? speed : 0,
                zoom = (code & 48) != 0 ? Math.max(1, speed / 16) << 4 : 0;
        return String.format(
                java.util.Locale.ROOT,
                "A50F01%02X%02X%02X%02X%02X",
                code,
                horizontal,
                vertical,
                zoom,
                (0xA5 + 0x0F + 1 + code + horizontal + vertical + zoom) & 255);
    }

    private VideoSessionRespVO response(VideoOperation op) {
        Map<String, String> urls = new LinkedHashMap<>();
        // 内部调用只返回状态；浏览器与观看租约在明确入口签发自己的凭据。
        return new VideoSessionRespVO()
                .setId(op.getId())
                .setRecordTaskId(op.getRecordTaskId())
                .setChannelId(op.getChannelId())
                .setStreamProfile(op.getStreamProfile())
                .setResolvedStreamProfile(VideoStreamIdentification.profileOf(op.getStreamIdentification()))
                .setStreamProfileSwitchSupported(op.getKind() == VideoOperation.Kind.PREVIEW
                        && verifiedDualStream(op.getChannelId())
                        && VideoStreamIdentification.isSdpAttribute(op.getStreamIdentification()))
                .setState(op.getState().name())
                .setMessage(op.getMessage())
                .setPlayUrls(urls)
                .setProgress(downloadProgress(op));
    }

    private VideoTaskRespVO taskResponse(VideoOperation op) {
        return new VideoTaskRespVO()
                .setRequestId(op.getId())
                .setState(op.getState().name())
                .setMessage(op.getMessage())
                .setRecords(op.getRecords())
                .setTotal(op.getTotal())
                .setReceived(op.getRecords().size())
                .setPayload(op.getPayload());
    }

    /**
     * 播放凭据到期时间（秒级时间戳）。
     *
     * <p>凭据有效期独立于会话：会话可以一直播，凭据到期后页面重新查询会话即可拿到新凭据，
     * 这样分享出去的地址不会长期有效。
     */
    /**
     * 下载进度。
     *
     * <p>按已经播了多久除以请求的时间区间估算：设备是按倍速发的，用真实时钟算会偏，
     * 所以只在设备给了倍速时按倍速折算。运行态未聚合最终文件结果，估算最多99%，
     * 终态返回空，不能把失败、收流结束或经过足够时间当作文件已完成。
     */
    private Integer downloadProgress(VideoOperation op) {
        if (op.getKind() != VideoOperation.Kind.DOWNLOAD || op.getReadyAt() <= 0) return null;
        if (op.terminal()) return null;
        if (op.getStartTime() == null || op.getEndTime() == null) return null;
        long span = java.time.Duration.between(op.getStartTime(), op.getEndTime()).toMillis();
        if (span <= 0) return null;
        long elapsed = (now() - op.getReadyAt()) * Math.max(1, op.getDownloadSpeed());
        return (int) Math.max(0, Math.min(99, elapsed * 100 / span));
    }

    /**
     * 内部截图凭据仅用于就绪的实时会话，不冒充浏览器用户。
     */
    public static String snapshotPlayToken(VideoOperation op, VideoRuntimeProperties properties) {
        if (op.getKind() != VideoOperation.Kind.PREVIEW || op.getState() != READY
                || op.getDeadline() <= System.currentTimeMillis())
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        return purposePlayToken(op, properties, "snapshot", null);
    }

    private static String purposePlayToken(VideoOperation op, VideoRuntimeProperties properties,
                                           String purpose, Long userId) {
        long limit = System.currentTimeMillis() + properties.getPlayTokenSeconds() * 1000L;
        Map<String, Object> claims = new LinkedHashMap<>(Map.of(
                "sub", op.getId(), "aud", "iot-video-play", "tenant", op.getTenantId(),
                "exp", Math.min(limit, op.getDeadline()) / 1000, "purpose", purpose,
                "node", op.getMediaServerId(), "channel", op.getChannelId(), "device", op.getDeviceId(),
                "kind", op.getKind().name()));
        if (userId != null) claims.put("user", userId);
        return cn.hutool.jwt.JWTUtil.createToken(claims, properties.getHookSecret().getBytes(StandardCharsets.UTF_8));
    }

    private long now() {
        return System.currentTimeMillis();
    }
}
