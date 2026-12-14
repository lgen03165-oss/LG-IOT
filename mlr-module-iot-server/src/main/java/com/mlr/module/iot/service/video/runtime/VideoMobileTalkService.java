package com.mlr.module.iot.service.video.runtime;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO;
import com.mlr.module.iot.service.video.broadcast.VideoTalkService;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Objects;
import java.util.UUID;

/** 手机麦克风沿原生对讲收发；只持有本人限时音频，不创建推流主档或开放节点配置。 */
@Service
@RequiredArgsConstructor
public class VideoMobileTalkService {
    public static final String MICROPHONE_APP = "app-talk";
    private final VideoRuntimeStore store;
    private final VideoRuntimeService runtime;
    private final VideoTalkService talks;
    private final VideoRuntimeProperties properties;
    private final VideoChannelService channels;
    private final VideoMediaServerService nodes;
    private final VideoZlmClient media;
    private final com.mlr.module.iot.service.video.camera.VideoCameraAudio cameraAudio;

    /** 申请本人限时会话，新客户端的操作编号由服务端生成。 */
    public VideoSessionRespVO start(Long channelId, String requestId) {
        runtime.enabled();
        Long tenant = TenantContextHolder.getRequiredTenantId(), user = user();
        return store.locked("mobile-talk:" + tenant + ":" + channelId, () -> {
            if (requestId != null) {
                // 保留已安装旧包提交同一编号时读取本人原会话的行为。
                var previous = store.operations().stream()
                        .filter(op -> Objects.equals(op.getTenantId(), tenant)
                                && Objects.equals(op.getMobileTalkUserId(), user)
                                && Objects.equals(op.getMobileTalkRequestId(), requestId))
                        .findFirst();
                if (previous.isPresent()) {
                    if (!Objects.equals(previous.get().getChannelId(), channelId)) {
                        throw exception(INVALID_ARGUMENT);
                    }
                    return status(previous.get().getId());
                }
            }
            capable(channelId);
            var started = talks.start(channelId);
            return store.locked(started.getId(), () -> {
                var op = store.get(started.getId());
                if (op == null || op.terminal()) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
                op.setMobileTalkUserId(user);
                op.setMobileTalkRequestId(requestId == null ? op.getId() : requestId);
                op.setMobileTalkStream("mic-" + op.getId());
                op.setMobileTalkToken(UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", ""));
                op.setMobileTalkExpiresAt(expiration(op));
                store.save(op);
                return view(op);
            });
        });
    }

    public VideoSessionRespVO status(String id) {
        return store.locked(id, () -> {
            var op = owned(id, false);
            return view(op);
        });
    }

    public VideoSessionRespVO renew(String id) {
        return store.locked(id, () -> {
            var op = owned(id, true);
            capable(op.getChannelId());
            op.setMobileTalkExpiresAt(expiration(op));
            store.save(op);
            return view(op);
        });
    }

    public String publish(String id, String sdp) {
        if (sdp == null || sdp.length() > 65536 || !sdp.startsWith("v=0")
                || !sdp.contains("m=audio ") || sdp.contains("m=video ") || !sdp.contains("PCMA/8000"))
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        return store.locked(id, () -> {
            var op = owned(id, true);
            capable(op.getChannelId());
            return media.publishMicrophone(nodes.getMediaServer(op.getMediaServerId()), op.getMobileTalkStream(), op.getMobileTalkToken(), sdp);
        });
    }

    /** 收听设备音频使用当前用户的原生短期播放凭据，不开放麦克风流播放。 */
    public String listen(String id, String sdp) {
        if (sdp == null || sdp.length() > 65536 || !sdp.startsWith("v=0") || !sdp.contains("m=audio ") || sdp.contains("m=video ")) throw exception(INVALID_ARGUMENT);
        return store.locked(id, () -> {
            var op = owned(id, true);
            capable(op.getChannelId());
            if (op.isAudioOutputTalk()) {
                // 不签发扬声器的空流；只使用当前用户仍有效的同通道实时观看权。
                for (var preview : store.operations()) {
                    if (preview.getKind() != VideoOperation.Kind.PREVIEW || preview.getState() != VideoOperation.State.READY
                            || !Objects.equals(preview.getTenantId(), op.getTenantId()) || !Objects.equals(preview.getChannelId(), op.getChannelId())
                            || !Objects.equals(preview.getMediaServerId(), op.getMediaServerId())) continue;
                    for (var lease : preview.getViewers().values()) {
                        if (!Objects.equals(lease.getUserId(), user()) || !"ACTIVE".equals(lease.getState()) || lease.getExpiresAt() <= System.currentTimeMillis()) continue;
                        var session = runtime.viewerSession(lease.getId(), user()).getSession();
                        return media.negotiateAudio(nodes.getMediaServer(preview.getMediaServerId()),
                                "rtp", preview.getStream(), listenToken(session), sdp, "play");
                    }
                }
                throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            }
            return media.negotiateAudio(nodes.getMediaServer(op.getMediaServerId()),
                    "rtp", op.getStream(), listenToken(view(op)), sdp, "play");
        });
    }

    private String listenToken(VideoSessionRespVO session) {
        // 音频 SDP 经私网 API 协商，复用当前原流的播放凭据，公网 WebRTC 信令端口可独立关闭。
        if (session != null && session.getPlayUrls() != null) {
            for (String url : session.getPlayUrls().values()) {
                String token = UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("token");
                if (token != null && !token.isBlank()) {
                    return token;
                }
            }
        }
        throw exception(VIDEO_RUNTIME_UNAVAILABLE);
    }

    /** 设备已给出接收地址，且麦克风流已到节点后才允许送音频。 */
    public VideoSessionRespVO speak(String id) {
        return store.locked(id, () -> {
            var op = owned(id, true);
            capable(op.getChannelId());
            if (op.getState() != VideoOperation.State.READY || op.getRemoteHost() == null || op.getRemotePort() == null)
                throw exception(VIDEO_OPERATION_UNSUPPORTED);
            var node = nodes.getMediaServer(op.getMediaServerId());
            if (!media.streamExists(node, MICROPHONE_APP, op.getMobileTalkStream())) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            if (op.getRemoteSsrc() == null) {
                if (cameraAudio.enabled(op)) {
                    int port = cameraAudio.prepare(op, node, () -> runtime.stopMobileTalk(op.getId()));
                    op.setRemoteSsrc(op.getSsrc()); store.save(op);
                    media.startMicrophoneRtp(node, MICROPHONE_APP, op.getMobileTalkStream(), op.getSsrc(), cameraAudio.relayHost(), port, false);
                } else if (op.isAudioOutputTalk()) {
                    if (op.getLocalAudioPort() == null) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
                    if (!op.isRtpClosed()) { media.close(node, op.getStream()); op.setRtpClosed(true); store.save(op); }
                    media.startMicrophoneRtp(node, MICROPHONE_APP, op.getMobileTalkStream(), op.getSsrc(), op.getRemoteHost(), op.getRemotePort(), op.isRemoteUdp(), op.getLocalAudioPort());
                } else media.startMicrophoneRtp(node, MICROPHONE_APP, op.getMobileTalkStream(), op.getSsrc(), op.getRemoteHost(), op.getRemotePort(), op.isRemoteUdp());
                op.setRemoteSsrc(op.getSsrc());
                store.save(op);
            }
            if (cameraAudio.enabled(op)) cameraAudio.awaitAudio(op.getId());
            return view(op);
        });
    }

    public VideoSessionRespVO stop(String id) {
        owned(id, false);
        return runtime.stopMobileTalk(id);
    }

    private VideoOperation owned(String id, boolean active) {
        runtime.enabled();
        var op = store.get(id);
        if (op == null || op.getKind() != VideoOperation.Kind.TALK || !Objects.equals(op.getTenantId(), TenantContextHolder.getRequiredTenantId())
                || op.getMobileTalkUserId() == null || !Objects.equals(op.getMobileTalkUserId(), user())) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        if (active) channels.getChannel(op.getChannelId());
        if (active && (op.terminal() || op.getState() == VideoOperation.State.STOPPING || op.getMobileTalkExpiresAt() <= System.currentTimeMillis()))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        return op;
    }
    private void capable(Long id) {
        var channel = channels.getChannel(id);
        String resource = properties.getMobileTalkVerifiedResources().get(id);
        if (resource == null || resource.isBlank() || !Boolean.TRUE.equals(channel.getEnableBroadcast()) || !Boolean.TRUE.equals(channel.getHasAudio())) throw exception(VIDEO_OPERATION_UNSUPPORTED);
    }
    private Long user() {
        Long id = SecurityFrameworkUtils.getLoginUserId();
        if (id == null || id <= 0) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        return id;
    }
    private long expiration(VideoOperation op) { return Math.min(op.getDeadline(), System.currentTimeMillis() + properties.getViewerLeaseSeconds() * 1000L); }
    private VideoSessionRespVO view(VideoOperation op) {
        return runtime.browserPlaybackSession(op.getId(), user()).setExpiresAt(op.getMobileTalkExpiresAt());
    }
}
