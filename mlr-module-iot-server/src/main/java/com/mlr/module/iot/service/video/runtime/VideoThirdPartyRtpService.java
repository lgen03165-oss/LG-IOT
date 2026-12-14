package com.mlr.module.iot.service.video.runtime;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 第三方 RTP/PS 收发。
 *
 * <p>给非国标的外部系统用：对方要往平台推一路 PS 流，或者要平台把某路流发到它指定的地址。
 * 与国标点播的区别是没有 SIP 信令，地址与 SSRC 由调用方给。
 *
 * <p>每一路收发都登记在运行状态里，带过期时间；忘了关的会被巡检按超时收敛并释放端口，
 * 不会在媒体节点上留下没人认领的收流端口。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class VideoThirdPartyRtpService {

    private final VideoRuntimeProperties properties;
    private final VideoRuntimeStore store;
    private final VideoMediaServerService nodes;
    private final VideoZlmClient media;
    private final VideoRuntimeService runtime;

    /**
     * 开一个收流端口等外部系统推流。
     *
     * @param ssrc 对方将要使用的 SSRC，留空表示不校验
     * @param streamMode UDP、TCP-PASSIVE 或 TCP-ACTIVE
     * @return 登记号、端口与播放地址
     */
    public Map<String, Object> openReceive(Long mediaServerId, String ssrc, String streamMode) {
        runtime.enabled();
        VideoMediaServerDO node = nodes.chooseMediaServer(mediaServerId);
        if (node == null) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        String mode = streamMode == null ? "UDP" : streamMode;
        if (!java.util.Set.of("UDP", "TCP-PASSIVE", "TCP-ACTIVE").contains(mode))
            throw exception(INVALID_ARGUMENT);
        String id = UUID.randomUUID().toString().replace("-", "");
        String stream = "third-" + id.substring(0, 12);
        String value = ssrc == null || ssrc.isBlank() ? "0" : ssrc;
        if (!value.matches("[0-9]{1,10}")) throw exception(INVALID_ARGUMENT);
        media.verifyHooks(node);
        // 与国标点播一样先占流名：到流回调靠流名反查会话，不占就永远等不到就绪。
        store.claimStream(stream, id);
        int port;
        try {
            port = media.open(node, stream, value, mode);
        } catch (RuntimeException ex) {
            store.releaseStream(stream, id);
            throw ex;
        }
        VideoOperation op = new VideoOperation();
        op.setId(id);
        op.setTenantId(TenantContextHolder.getRequiredTenantId());
        op.setKind(VideoOperation.Kind.THIRD_PARTY);
        op.setState(VideoOperation.State.STARTING);
        op.setMediaServerId(node.getId());
        op.setStream(stream);
        op.setSsrc(value);
        op.setStreamMode(mode);
        op.setRtpRequested(true);
        op.setCleanupRequired(true);
        op.setDeadline(System.currentTimeMillis() + properties.getThirdPartyMaxSeconds() * 1000L);
        op.setRetainUntil(System.currentTimeMillis() + properties.getRetentionSeconds() * 1000L);
        store.save(op);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("mediaServerId", node.getId());
        result.put("host", node.getSdpHost() == null ? node.getStreamHost() : node.getSdpHost());
        result.put("port", port);
        result.put("ssrc", value);
        result.put("stream", stream);
        result.put("playUrls", runtime.playUrls(node, "rtp", stream));
        return result;
    }

    /** 关掉一路第三方收流并释放端口。 */
    public void closeReceive(String id) {
        VideoOperation op = owned(id, VideoOperation.Kind.THIRD_PARTY);
        runtime.stop(op.getId());
    }

    /**
     * 把平台上的一路流发到外部系统指定的地址。
     *
     * @param sourceId 要发送的会话号，取自点播或第三方收流的登记
     */
    public Map<String, Object> startSend(String sourceId, String host, Integer port, String ssrc, boolean udp) {
        runtime.enabled();
        VideoOperation source = store.get(sourceId);
        if (source == null
                || !Objects.equals(source.getTenantId(), TenantContextHolder.getRequiredTenantId())
                || source.getState() != VideoOperation.State.READY
                || source.getStream() == null)
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        if (host == null || port == null || ssrc == null || !ssrc.matches("[0-9]{1,10}"))
            throw exception(INVALID_ARGUMENT);
        VideoMediaServerDO node = nodes.getMediaServer(source.getMediaServerId());
        String app = source.getSourceApp() == null ? "rtp" : source.getSourceApp();
        int localPort = media.startSendRtp(node, app, source.getStream(), ssrc, host, port, udp);
        VideoOperation op = new VideoOperation();
        op.setId(UUID.randomUUID().toString().replace("-", ""));
        op.setTenantId(source.getTenantId());
        op.setKind(VideoOperation.Kind.THIRD_PARTY_SEND);
        op.setState(VideoOperation.State.READY);
        op.setMediaServerId(node.getId());
        op.setSourceApp(app);
        op.setStream(source.getStream());
        op.setSourceSessionId(sourceId);
        op.setRemoteHost(host);
        op.setRemotePort(port);
        op.setRemoteSsrc(ssrc);
        op.setRemoteUdp(udp);
        op.setReadyAt(System.currentTimeMillis());
        op.setDeadline(System.currentTimeMillis() + properties.getThirdPartyMaxSeconds() * 1000L);
        op.setRetainUntil(System.currentTimeMillis() + properties.getRetentionSeconds() * 1000L);
        store.save(op);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", op.getId());
        result.put("localPort", localPort);
        return result;
    }

    /** 停止一路第三方发送。 */
    public void stopSend(String id) {
        VideoOperation op = owned(id, VideoOperation.Kind.THIRD_PARTY_SEND);
        try {
            media.stopSendRtp(
                    nodes.getMediaServer(op.getMediaServerId()),
                    op.getSourceApp() == null ? "rtp" : op.getSourceApp(),
                    op.getStream(),
                    op.getRemoteSsrc());
        } catch (RuntimeException ex) {
            op.setMessage(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_THIRD_PARTY_RTP_SERVICE_STOP_SEND_MESSAGE);
            store.save(op);
            throw ex;
        }
        op.setState(VideoOperation.State.STOPPED);
        op.setMessage("已停止发送");
        store.save(op);
    }

    private VideoOperation owned(String id, VideoOperation.Kind kind) {
        VideoOperation op = id == null ? null : store.get(id);
        if (op == null
                || op.getKind() != kind
                || !Objects.equals(op.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        return op;
    }
}
