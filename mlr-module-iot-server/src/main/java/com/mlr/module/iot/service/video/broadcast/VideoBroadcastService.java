package com.mlr.module.iot.service.video.broadcast;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoBroadcastReqVO;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO;
import com.mlr.module.iot.core.video.VideoGatewayEvent;
import com.mlr.module.iot.core.video.VideoSipCommand;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamPushDO;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.device.VideoDeviceService;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;
import com.mlr.module.iot.service.video.runtime.VideoZlmClient;
import com.mlr.module.iot.service.video.source.VideoStreamSourceService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * 语音广播：把一路音频喊到设备的喇叭上。
 *
 * <p>国标的广播是设备反向取流：平台先发 Broadcast 通知，设备收到后自己发起点播，平台再把音频发给它。
 * 因此这里分两步——发通知时只登记待广播，设备来点播了才真正发流并应答，不在设备没来之前就说广播已经开始。
 *
 * <p>音频来源取自本租户已登记的推流来源（页面推上来的麦克风音频即属此类），
 * 不接受调用方直接指定媒体节点上的任意流，避免把别人的流喊到自己的设备上。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class VideoBroadcastService {

    private final VideoRuntimeProperties properties;
    private final VideoRuntimeStore store;
    private final VideoRuntimeService runtime;
    private final VideoStreamSourceService sources;
    private final VideoDeviceService devices;
    private final VideoChannelService channels;
    private final VideoMediaServerService nodes;
    private final VideoZlmClient media;

    /**
     * 发起语音广播。
     *
     * <p>返回的是一次“已发出广播通知”的登记，不代表设备已经在放音；设备是否真的来取流看登记状态。
     */
    public VideoTaskRespVO broadcast(VideoBroadcastReqVO req) {
        runtime.enabled();
        VideoChannelDO channel = channels.getChannel(req.getChannelId());
        if (!"GB28181".equals(channel.getSourceType()) || channel.getDeviceId() == null)
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        VideoDeviceDO device = devices.getDevice(channel.getDeviceId());
        VideoStreamPushDO audio = sources.getStreamPush(req.getPushId());
        if (!Boolean.TRUE.equals(audio.getPushing()) || audio.getMediaServerId() == null)
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        VideoMediaServerDO node = nodes.getMediaServer(audio.getMediaServerId());
        if (!media.streamExists(node, audio.getApp(), audio.getStream()))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        // 同一通道只允许一路广播：多路同时喊话设备侧会互相覆盖，先停再喊。
        VideoOperation existing = find(channel.getId());
        if (existing != null) throw exception(VIDEO_RUNTIME_BUSY);
        VideoOperation op = runtime.newOperation(device, VideoOperation.Kind.BROADCAST);
        op.setChannelId(channel.getId());
        op.setGbChannelId(channel.getSourceChannelId());
        op.setMediaServerId(node.getId());
        op.setSourceApp(audio.getApp());
        op.setStream(audio.getStream());
        store.save(op);
        runtime.send(runtime.envelope(op, VideoSipCommand.Type.BROADCAST));
        return new VideoTaskRespVO()
                .setRequestId(op.getId())
                .setState(op.getState().name())
                .setMessage("已向设备发出广播通知，等待设备取流");
    }

    /**
     * 用媒体节点上已有的一路流作为音频源，对通道发起广播。
     *
     * <p>给级联用：上级把音频推到平台后，那路流就是音频源。与页面发起的广播走同一条设备侧链路，
     * 区别只在音频从哪来。
     */
    public VideoTaskRespVO broadcastFromStream(Long channelId, Long mediaServerId, String app, String stream) {
        runtime.enabled();
        VideoChannelDO channel = channels.getChannel(channelId);
        if (!"GB28181".equals(channel.getSourceType()) || channel.getDeviceId() == null)
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        VideoDeviceDO device = devices.getDevice(channel.getDeviceId());
        VideoMediaServerDO node = nodes.getMediaServer(mediaServerId);
        if (!media.streamExists(node, app, stream)) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        if (find(channel.getId()) != null) throw exception(VIDEO_RUNTIME_BUSY);
        VideoOperation op = runtime.newOperation(device, VideoOperation.Kind.BROADCAST);
        op.setChannelId(channel.getId());
        op.setGbChannelId(channel.getSourceChannelId());
        op.setMediaServerId(node.getId());
        op.setSourceApp(app);
        op.setStream(stream);
        store.save(op);
        runtime.send(runtime.envelope(op, VideoSipCommand.Type.BROADCAST));
        return new VideoTaskRespVO()
                .setRequestId(op.getId())
                .setState(op.getState().name())
                .setMessage("已向设备发出广播通知，等待设备取流");
    }

    /**
     * 设备反向点播。
     *
     * <p>只应答本平台刚刚通知过、且还在等待的那一路广播；设备自己冒出来的点播一律回绝。
     * 音频只发到设备注册时的地址，不发到设备在 SDP 里自报的其他地址。
     */
    public void deviceInvite(VideoGatewayEvent event, VideoDeviceDO device) {
        VideoOperation op = pending(device.getId(), event.getChannelGbId());
        if (op == null) {
            answer(device, event.getInviteId(), 488, null);
            log.warn("[deviceInvite][设备{}发来的点播没有对应的广播登记，已回绝]", device.getGbDeviceId());
            return;
        }
        store.locked(
                op.getId(),
                () -> {
                    VideoOperation current = store.get(op.getId());
                    if (current == null || current.terminal()) {
                        answer(device, event.getInviteId(), 488, null);
                        return null;
                    }
                    if (event.getRtpPort() == null
                            || event.getRtpHost() == null
                            || !Objects.equals(event.getRtpHost(), device.getIp())) {
                        // 设备要求把音频发到别的地址：这是设备自报内容，发出去等于替它向第三方推流。
                        answer(device, event.getInviteId(), 488, null);
                        current.setState(VideoOperation.State.FAILED);
                        current.setMessage("设备要求的收流地址与注册来源不一致");
                        store.save(current);
                        log.warn("[deviceInvite][设备{}收流地址与注册来源不一致，已回绝]", device.getGbDeviceId());
                        return null;
                    }
                    String ssrc =
                            event.getSsrc() == null || event.getSsrc().isBlank()
                                    ? String.format("%010d", System.nanoTime() % 1000000000L)
                                    : event.getSsrc();
                    try {
                        VideoMediaServerDO node = nodes.getMediaServer(current.getMediaServerId());
                        // 当前仅 UDP 使用 ACK 延迟；TCP 继续沿用连接协商时机。
                        if (Boolean.TRUE.equals(device.getBroadcastPushAfterAck()) && "UDP".equals(event.getStreamMode())) {
                            prepareAckBroadcast(current, event, device, node, ssrc);
                            return null;
                        }
                        int localPort =
                                media.startSendRtp(
                                        node,
                                        current.getSourceApp(),
                                        current.getStream(),
                                        ssrc,
                                        event.getRtpHost(),
                                        event.getRtpPort(),
                                        !"TCP-ACTIVE".equals(event.getStreamMode())
                                                && !"TCP-PASSIVE".equals(event.getStreamMode()));
                        current.setInviteId(event.getInviteId());
                        current.setRemoteHost(event.getRtpHost());
                        current.setRemotePort(event.getRtpPort());
                        current.setRemoteSsrc(ssrc);
                        current.setRemoteUdp(!"TCP-ACTIVE".equals(event.getStreamMode())
                                && !"TCP-PASSIVE".equals(event.getStreamMode()));
                        current.setState(VideoOperation.State.READY);
                        current.setReadyAt(System.currentTimeMillis());
                        // 广播有上限：没人停也会到点结束，不会一直往设备喇叭送音频。
                        long limit =
                                properties.getMaxSessionSeconds() > 0
                                        ? Math.min(
                                                properties.getMaxSessionSeconds(),
                                                properties.getBroadcastMaxSeconds())
                                        : properties.getBroadcastMaxSeconds();
                        current.setDeadline(System.currentTimeMillis() + limit * 1000L);
                        store.save(current);
                        answer(device, event.getInviteId(), 200, sdp(node, localPort, current));
                    } catch (RuntimeException ex) {
                        answer(device, event.getInviteId(), 500, null);
                        current.setState(VideoOperation.State.FAILED);
                        current.setMessage(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_BROADCAST_SERVICE_DEVICE_INVITE_MESSAGE);
                        store.save(current);
                        log.warn("[deviceInvite][设备{}广播发流失败]", device.getGbDeviceId(), ex);
                    }
                    return null;
                });
    }

    /** 在媒体节点的专用发送端口范围中保留逻辑预约，200 SDP 与后续发送使用同一端口。 */
    private void prepareAckBroadcast(VideoOperation operation, VideoGatewayEvent event, VideoDeviceDO device,
                                     VideoMediaServerDO node, String ssrc) {
        String range = node.getSendRtpPortRange();
        if (range == null || !range.matches("[0-9]{1,5}-[0-9]{1,5}"))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        String[] limits = range.split("-");
        int start = Integer.parseInt(limits[0]), end = Integer.parseInt(limits[1]);
        if (start < 1 || end > 65535 || start > end) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        int selected = store.locked("broadcast-send-port:" + node.getId(), () -> {
            var occupied = store.operations().stream()
                    .filter(item -> !item.terminal() && Objects.equals(item.getMediaServerId(), node.getId()))
                    .map(VideoOperation::getLocalAudioPort).filter(Objects::nonNull)
                    .collect(java.util.stream.Collectors.toSet());
            int port = java.util.stream.IntStream.rangeClosed(start, end)
                    .filter(value -> !occupied.contains(value)).findFirst()
                    .orElseThrow(() -> exception(VIDEO_RUNTIME_UNAVAILABLE));
            operation.setLocalAudioPort(port);
            operation.setInviteId(event.getInviteId());
            operation.setRemoteHost(event.getRtpHost());
            operation.setRemotePort(event.getRtpPort());
            operation.setSsrc(ssrc);
            operation.setRemoteUdp(true);
            operation.setDeadline(System.currentTimeMillis() + 20_000);
            operation.setMessage("等待设备 ACK 后开始发流");
            store.save(operation);
            return port;
        });
        answer(device, event.getInviteId(), 200, sdp(node, selected, operation));
    }

    /** 收到原对话 ACK 才向注册设备发送 RTP，重复 ACK 不会重复发流。 */
    public void deviceAcknowledged(VideoGatewayEvent event, VideoDeviceDO device) {
        var target = store.operations().stream().filter(op -> op.getKind() == VideoOperation.Kind.BROADCAST
                && Objects.equals(op.getInviteId(), event.getInviteId())
                && Objects.equals(op.getDeviceId(), device.getId())
                && Objects.equals(op.getTenantId(), device.getTenantId())).findFirst().orElse(null);
        if (target == null) return;
        store.locked(target.getId(), () -> {
            var op = store.get(target.getId());
            if (op == null || op.getState() != VideoOperation.State.PENDING || op.getLocalAudioPort() == null
                    || op.getDeadline() <= System.currentTimeMillis()) return null;
            try {
                var node = nodes.getMediaServer(op.getMediaServerId());
                int actual = media.startSendRtp(node, op.getSourceApp(), op.getStream(), op.getSsrc(),
                        op.getRemoteHost(), op.getRemotePort(), true, op.getLocalAudioPort());
                op.setRemoteSsrc(op.getSsrc());
                if (actual != op.getLocalAudioPort()) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
                op.setState(VideoOperation.State.READY);
                op.setReadyAt(System.currentTimeMillis());
                long limit = properties.getMaxSessionSeconds() > 0
                        ? Math.min(properties.getMaxSessionSeconds(), properties.getBroadcastMaxSeconds())
                        : properties.getBroadcastMaxSeconds();
                op.setDeadline(System.currentTimeMillis() + limit * 1000L);
                op.setMessage("设备已确认，开始发流");
                store.save(op);
            } catch (RuntimeException ex) {
                release(op, "收到 ACK 后媒体发流失败");
                op.setState(VideoOperation.State.FAILED);
                op.setMessage("收到 ACK 后媒体发流失败");
                store.save(op);
            }
            return null;
        });
    }

    /** 设备挂断广播：停止发送并收敛登记，不再向已经挂断的设备发音频。 */
    public void deviceEnded(VideoGatewayEvent event) {
        VideoOperation op =
                store.operations().stream()
                        .filter(item -> item.getKind() == VideoOperation.Kind.BROADCAST)
                        .filter(item -> Objects.equals(item.getInviteId(), event.getInviteId()))
                        .filter(item -> Objects.equals(item.getDeviceId(), event.getDeviceId()))
                        .filter(item -> Objects.equals(item.getTenantId(), event.getTenantId()))
                        .findFirst()
                        .orElse(null);
        if (op == null) return;
        release(op, "设备已结束广播");
    }

    /** 主动停止广播。 */
    public VideoTaskRespVO stop(String id) {
        runtime.enabled();
        VideoOperation op = store.get(id);
        if (op == null
                || op.getKind() != VideoOperation.Kind.BROADCAST
                || !Objects.equals(op.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        VideoDeviceDO device = devices.getDevice(op.getDeviceId());
        if (op.getInviteId() != null)
            runtime.send(
                    runtime.envelope(op, VideoSipCommand.Type.BROADCAST_STOP)
                            .setInviteId(op.getInviteId()));
        release(op, "已停止广播");
        return new VideoTaskRespVO()
                .setRequestId(op.getId())
                .setState(VideoOperation.State.STOPPED.name())
                .setMessage("已停止广播，设备编号" + device.getGbDeviceId());
    }

    /** 停止发送并收敛登记；媒体节点停发失败要说出来，不当作已经停了。 */
    private void release(VideoOperation op, String message) {
        try {
            if (op.getRemoteSsrc() != null)
                media.stopSendRtp(
                        nodes.getMediaServer(op.getMediaServerId()),
                        op.getSourceApp(),
                        op.getStream(),
                        op.getRemoteSsrc());
        } catch (RuntimeException ex) {
            op.setMessage(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_BROADCAST_SERVICE_RELEASE_MESSAGE);
            store.save(op);
            log.warn("[release][广播{}停止发送失败]", op.getId(), ex);
            return;
        }
        op.setState(VideoOperation.State.STOPPED);
        op.setMessage(message);
        op.setRetainUntil(System.currentTimeMillis() + properties.getRetentionSeconds() * 1000L);
        store.save(op);
    }

    /** 应答设备的反向点播。 */
    private void answer(VideoDeviceDO device, String inviteId, int status, String sdp) {
        VideoOperation carrier = new VideoOperation();
        carrier.setId(java.util.UUID.randomUUID().toString().replace("-", ""));
        carrier.setTenantId(device.getTenantId());
        carrier.setDeviceId(device.getId());
        carrier.setGbDeviceId(device.getGbDeviceId());
        carrier.setKind(VideoOperation.Kind.BROADCAST);
        var binding = store.binding(device.getId());
        if (binding == null) return;
        carrier.setGatewayId(binding.gatewayId());
        carrier.setRegistrationId(binding.registrationId());
        runtime.send(
                runtime.envelope(carrier, VideoSipCommand.Type.BROADCAST_ANSWER)
                        .setInviteId(inviteId)
                        .setStatusCode(status)
                        .setSdp(sdp));
    }

    /** 发给设备的应答 SDP：本端只发不收。 */
    private String sdp(VideoMediaServerDO node, int localPort, VideoOperation op) {
        String host =
                node.getSdpHost() == null || node.getSdpHost().isBlank()
                        ? node.getStreamHost()
                        : node.getSdpHost();
        return "v=0\r\no="
                + op.getGbDeviceId()
                + " 0 0 IN IP4 "
                + host
                + "\r\ns=Play\r\nc=IN IP4 "
                + host
                + "\r\nt=0 0\r\nm=audio "
                + localPort
                + " "
                + (op.isRemoteUdp() ? "RTP/AVP" : "TCP/RTP/AVP")
                + " 8\r\na=sendonly\r\na=rtpmap:8 PCMA/8000\r\ny="
                + Objects.requireNonNullElse(op.getRemoteSsrc(), op.getSsrc())
                + "\r\n";
    }

    /** 该通道上未结束的广播登记。 */
    private VideoOperation find(Long channelId) {
        return store.operations().stream()
                .filter(item -> item.getKind() == VideoOperation.Kind.BROADCAST)
                .filter(item -> !item.terminal())
                .filter(item -> Objects.equals(item.getChannelId(), channelId))
                .filter(item -> Objects.equals(
                        item.getTenantId(), TenantContextHolder.getRequiredTenantId()))
                .findFirst()
                .orElse(null);
    }

    /** 等待设备取流的广播登记；设备不带通道编码时按设备匹配。 */
    private VideoOperation pending(Long deviceId, String channelGbId) {
        return store.operations().stream()
                .filter(item -> item.getKind() == VideoOperation.Kind.BROADCAST)
                .filter(item -> item.getState() == VideoOperation.State.PENDING && item.getInviteId() == null)
                .filter(item -> Objects.equals(item.getDeviceId(), deviceId))
                .filter(
                        item ->
                                channelGbId == null
                                        || channelGbId.equals(item.getGbChannelId())
                                        || channelGbId.equals(item.getGbDeviceId()))
                .findFirst()
                .orElse(null);
    }
}
