package com.mlr.module.iot.service.video.broadcast;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoBroadcastReqVO;
import com.mlr.module.iot.core.video.VideoGatewayEvent;
import com.mlr.module.iot.core.video.VideoSipCommand;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamPushDO;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.device.VideoDeviceService;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.*;
import com.mlr.module.iot.service.video.source.VideoStreamSourceService;

import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;

import java.util.*;
import java.util.function.Supplier;

/**
 * 语音广播回归。
 *
 * <p>广播是设备反向取流：平台先通知、设备再点播。盯住的是——没通知过的点播不受理、
 * 设备要求发到别处的地址不受理、设备没来之前不能说广播已经开始。
 */
class VideoBroadcastServiceTest {

    /** 内存版运行登记。 */
    static class Store implements VideoRuntimeStore {
        final Map<String, VideoOperation> data = new LinkedHashMap<>();
        final Map<String, String> streams = new LinkedHashMap<>();
        Binding binding;

        public VideoOperation get(String id) {
            return data.get(id);
        }

        public void save(VideoOperation operation) {
            data.put(operation.getId(), operation);
        }

        public void remove(String id) {
            data.remove(id);
        }

        public Collection<VideoOperation> operations() {
            return new ArrayList<>(data.values());
        }

        public <T> T locked(String id, Supplier<T> action) {
            return action.get();
        }

        public String claimStream(String streamName, String operationId) {
            // 与 Redis 实现一致：占到了返回自己，占不到返回当前占用者。
            String owner = streams.putIfAbsent(streamName, operationId);
            return owner == null ? operationId : owner;
        }

        public String streamOwner(String streamName) {
            return streams.get(streamName);
        }

        public void releaseStream(String streamName, String operationId) {
            streams.remove(streamName, operationId);
        }

        public void bind(Binding value) {
            binding = value;
        }

        public Binding binding(Long deviceId) {
            // 真实实现按 deviceId.toString() 取值，空设备直接炸；桩不能比它宽松。
            java.util.Objects.requireNonNull(deviceId, "设备编号不能为空");
            return binding;
        }

        public Collection<Binding> bindings() {
            return binding == null ? List.of() : List.of(binding);
        }

        final Map<String, java.util.List<Long>> momentSeries = new LinkedHashMap<>();

        public void recordMoment(String kind, Long deviceId, long epochMilli, int keep) {
            if (deviceId == null) return;
            var list = momentSeries.computeIfAbsent(kind + ":" + deviceId, key -> new ArrayList<>());
            list.add(epochMilli);
            // 与 Redis 实现一致：只留最近 keep 条。
            while (list.size() > keep) list.remove(0);
        }

        public java.util.List<Long> moments(String kind, Long deviceId) {
            if (deviceId == null) return java.util.List.of();
            return momentSeries.getOrDefault(kind + ":" + deviceId, java.util.List.of());
        }

        public void unbind(Long deviceId) {
            java.util.Objects.requireNonNull(deviceId, "设备编号不能为空");
        }
    }

    Store store;
    VideoRuntimeProperties props;
    VideoRuntimeService runtime;
    VideoStreamSourceService sources;
    VideoDeviceService devices;
    VideoChannelService channels;
    VideoMediaServerService nodes;
    VideoZlmClient media;
    VideoBroadcastService service;
    VideoDeviceDO device;
    VideoMediaServerDO node;

    @BeforeEach
    void setup() {
        TenantContextHolder.setTenantId(1L);
        store = new Store();
        props = new VideoRuntimeProperties();
        props.setEnabled(true);
        runtime = mock(VideoRuntimeService.class);
        sources = mock(VideoStreamSourceService.class);
        devices = mock(VideoDeviceService.class);
        channels = mock(VideoChannelService.class);
        nodes = mock(VideoMediaServerService.class);
        media = mock(VideoZlmClient.class);
        device =
                new VideoDeviceDO()
                        .setId(2L)
                        .setGbDeviceId("34020000001110000001")
                        .setIp("10.0.0.50")
                        .setPort(5060);
        device.setTenantId(1L);
        VideoChannelDO channel =
                new VideoChannelDO()
                        .setId(3L)
                        .setDeviceId(2L)
                        .setSourceType("GB28181")
                        .setChannelType("CHANNEL")
                        .setSourceChannelId("34020000001320000001");
        channel.setTenantId(1L);
        node =
                new VideoMediaServerDO()
                        .setId(4L)
                        .setEnabled(true)
                        .setSdpHost("10.0.0.2")
                        .setStreamHost("10.0.0.2");
        when(devices.getDevice(2L)).thenReturn(device);
        when(channels.getChannel(3L)).thenReturn(channel);
        when(nodes.getMediaServer(4L)).thenReturn(node);
        when(sources.getStreamPush(5L)).thenReturn(audio(true));
        when(media.streamExists(node, "live", "mic")).thenReturn(true);
        store.bind(
                new VideoRuntimeStore.Binding(
                        2L,
                        1L,
                        "gateway",
                        System.currentTimeMillis() + 60000,
                        "registration",
                        "UDP",
                        "10.0.0.50",
                        5060));
        // 运行登记与命令信封沿用点播那一套，这里只关心广播自身的判断。
        when(runtime.newOperation(any(), any()))
                .thenAnswer(
                        call -> {
                            VideoOperation op = new VideoOperation();
                            op.setId("broadcast-1");
                            op.setTenantId(1L);
                            op.setDeviceId(2L);
                            op.setGbDeviceId(device.getGbDeviceId());
                            op.setGatewayId("gateway");
                            op.setRegistrationId("registration");
                            op.setKind(call.getArgument(1));
                            op.setState(VideoOperation.State.PENDING);
                            op.setDeadline(System.currentTimeMillis() + 30000);
                            return op;
                        });
        when(runtime.envelope(any(), any()))
                .thenAnswer(
                        call -> {
                            VideoOperation op = call.getArgument(0);
                            return new VideoSipCommand()
                                    .setRequestId(op.getId())
                                    .setGatewayId(op.getGatewayId())
                                    .setTenantId(op.getTenantId())
                                    .setDeviceId(op.getDeviceId())
                                    .setGbDeviceId(op.getGbDeviceId())
                                    .setChannelGbId(op.getGbChannelId())
                                    .setType(call.getArgument(1));
                        });
        service =
                new VideoBroadcastService(
                        props, store, runtime, sources, devices, channels, nodes, media);
    }

    @AfterEach
    void clear() {
        TenantContextHolder.clear();
    }

    /** 音频来源没在推流就不喊：否则设备接了个没有声音的会话。 */
    @Test
    void broadcastRequiresLiveAudioSource() {
        when(sources.getStreamPush(5L)).thenReturn(audio(false));
        assertThrows(
                ServiceException.class,
                () -> service.broadcast(new VideoBroadcastReqVO().setChannelId(3L).setPushId(5L)));
        verify(runtime, never()).send(any());
    }

    /** 通知已发出但设备还没来取流：状态停在等待，不能说广播已经开始。 */
    @Test
    void broadcastOnlyAnnouncesUntilDeviceInvites() {
        var task = service.broadcast(new VideoBroadcastReqVO().setChannelId(3L).setPushId(5L));
        assertEquals("PENDING", task.getState());
        assertEquals(VideoSipCommand.Type.BROADCAST, commands().get(0).getType());
        verify(media, never())
                .startSendRtp(any(), anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean());
    }

    /** 同一通道不许同时两路广播：设备侧会互相覆盖。 */
    @Test
    void secondBroadcastOnSameChannelIsRejected() {
        service.broadcast(new VideoBroadcastReqVO().setChannelId(3L).setPushId(5L));
        store.data.get("broadcast-1").setChannelId(3L);
        assertThrows(
                ServiceException.class,
                () -> service.broadcast(new VideoBroadcastReqVO().setChannelId(3L).setPushId(5L)));
    }

    /** 没被通知过的设备自己发来点播：明确回绝，绝不发流。 */
    @Test
    void unannouncedDeviceInviteIsRejected() {
        service.deviceInvite(invite("10.0.0.50", "inv-1"), device);
        assertEquals(488, answer().getStatusCode());
        verify(media, never())
                .startSendRtp(any(), anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean());
    }

    /** 设备要求把音频发到注册来源以外的地址：回绝，不替设备向第三方推流。 */
    @Test
    void deviceInviteToForeignAddressIsRejected() {
        service.broadcast(new VideoBroadcastReqVO().setChannelId(3L).setPushId(5L));
        service.deviceInvite(invite("10.0.0.99", "inv-1"), device);
        assertEquals(488, answer().getStatusCode());
        assertEquals(VideoOperation.State.FAILED, store.data.get("broadcast-1").getState());
        verify(media, never())
                .startSendRtp(any(), anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean());
    }

    /** 设备来取流：把音频发过去并用媒体节点的发送端口应答 200。 */
    @Test
    void deviceInviteStartsSendingAndAnswers() {
        when(media.startSendRtp(node, "live", "mic", "0102030405", "10.0.0.50", 40000, true))
                .thenReturn(50000);
        service.broadcast(new VideoBroadcastReqVO().setChannelId(3L).setPushId(5L));

        service.deviceInvite(invite("10.0.0.50", "inv-1"), device);

        verify(media).startSendRtp(node, "live", "mic", "0102030405", "10.0.0.50", 40000, true);
        VideoSipCommand answer = answer();
        assertEquals(200, answer.getStatusCode());
        assertEquals("inv-1", answer.getInviteId());
        assertTrue(answer.getSdp().contains("m=audio 50000 RTP/AVP 8"), answer.getSdp());
        assertTrue(answer.getSdp().contains("y=0102030405"), answer.getSdp());
        assertTrue(answer.getSdp().contains("a=sendonly"), answer.getSdp());
        assertEquals(VideoOperation.State.READY, store.data.get("broadcast-1").getState());
    }

    /** UDP 等待 ACK 时先应答端口，未收到匹配 ACK 前不得向设备发音频。 */
    @Test
    void udpBroadcastWaitsForMatchingAck() {
        device.setBroadcastPushAfterAck(true);
        node.setSendRtpPortRange("50000-50010");
        when(media.startSendRtp(node, "live", "mic", "0102030405", "10.0.0.50", 40000, true, 50000))
                .thenReturn(50000);
        service.broadcast(new VideoBroadcastReqVO().setChannelId(3L).setPushId(5L));

        service.deviceInvite(invite("10.0.0.50", "inv-1"), device);
        assertTrue(answer().getSdp().contains("m=audio 50000 RTP/AVP 8"));
        assertEquals(VideoOperation.State.PENDING, store.data.get("broadcast-1").getState());
        service.deviceAcknowledged(invite("10.0.0.50", "other"), device);
        verify(media, never()).startSendRtp(any(), anyString(), anyString(), anyString(), anyString(),
                anyInt(), anyBoolean(), anyInt());

        var ack = invite("10.0.0.50", "inv-1").setType(VideoGatewayEvent.Type.DEVICE_INVITE_ACK);
        service.deviceAcknowledged(ack, device);
        service.deviceAcknowledged(ack, device);
        verify(media, times(1)).startSendRtp(node, "live", "mic", "0102030405", "10.0.0.50", 40000, true, 50000);
        assertEquals(VideoOperation.State.READY, store.data.get("broadcast-1").getState());
    }

    /** 设备挂断：停止发送并收敛登记，不继续往已挂断的设备发音频。 */
    @Test
    void deviceByeStopsSending() {
        when(media.startSendRtp(node, "live", "mic", "0102030405", "10.0.0.50", 40000, true))
                .thenReturn(50000);
        service.broadcast(new VideoBroadcastReqVO().setChannelId(3L).setPushId(5L));
        service.deviceInvite(invite("10.0.0.50", "inv-1"), device);

        service.deviceEnded(
                new VideoGatewayEvent()
                        .setType(VideoGatewayEvent.Type.SESSION_ENDED)
                        .setInviteId("inv-1")
                        .setDeviceId(2L)
                        .setTenantId(1L));

        verify(media).stopSendRtp(node, "live", "mic", "0102030405");
        assertEquals(VideoOperation.State.STOPPED, store.data.get("broadcast-1").getState());
    }

    /** 媒体节点停发失败时不谎称已停：状态留着并写明需要人工确认。 */
    @Test
    void failedStopIsReportedInsteadOfPretendingStopped() {
        when(media.startSendRtp(node, "live", "mic", "0102030405", "10.0.0.50", 40000, true))
                .thenReturn(50000);
        doThrow(new ServiceException(500, "媒体节点请求失败"))
                .when(media)
                .stopSendRtp(node, "live", "mic", "0102030405");
        service.broadcast(new VideoBroadcastReqVO().setChannelId(3L).setPushId(5L));
        service.deviceInvite(invite("10.0.0.50", "inv-1"), device);

        service.stop("broadcast-1");

        VideoOperation op = store.data.get("broadcast-1");
        assertEquals(VideoOperation.State.READY, op.getState());
        assertTrue(op.getMessage().contains("需人工确认"), op.getMessage());
    }

    /** 广播有时长上限：就绪后的期限按配置收敛，不会无限期一直发。 */
    @Test
    void readyBroadcastHasBoundedDeadline() {
        props.setBroadcastMaxSeconds(120);
        when(media.startSendRtp(node, "live", "mic", "0102030405", "10.0.0.50", 40000, true))
                .thenReturn(50000);
        service.broadcast(new VideoBroadcastReqVO().setChannelId(3L).setPushId(5L));

        service.deviceInvite(invite("10.0.0.50", "inv-1"), device);

        long deadline = store.data.get("broadcast-1").getDeadline();
        long expected = System.currentTimeMillis() + 120_000;
        assertTrue(deadline <= expected + 2000 && deadline > System.currentTimeMillis(),
                "广播期限应落在配置的上限内，实际=" + deadline);
    }

    private VideoGatewayEvent invite(String rtpHost, String inviteId) {
        return new VideoGatewayEvent()
                .setType(VideoGatewayEvent.Type.DEVICE_INVITE)
                .setDeviceId(2L)
                .setTenantId(1L)
                .setGbDeviceId(device.getGbDeviceId())
                .setChannelGbId("34020000001320000001")
                .setInviteId(inviteId)
                .setRtpHost(rtpHost)
                .setRtpPort(40000)
                .setSsrc("0102030405")
                .setStreamMode("UDP");
    }

    private VideoStreamPushDO audio(boolean pushing) {
        VideoStreamPushDO push = new VideoStreamPushDO();
        push.setId(5L);
        push.setTenantId(1L);
        push.setApp("live");
        push.setStream("mic");
        push.setPushing(pushing);
        push.setMediaServerId(pushing ? 4L : null);
        return push;
    }

    private List<VideoSipCommand> commands() {
        ArgumentCaptor<VideoSipCommand> captor = ArgumentCaptor.forClass(VideoSipCommand.class);
        verify(runtime, atLeast(0)).send(captor.capture());
        return captor.getAllValues();
    }

    private VideoSipCommand answer() {
        return commands().stream()
                .filter(item -> item.getType() == VideoSipCommand.Type.BROADCAST_ANSWER)
                .findFirst()
                .orElseThrow();
    }
}
