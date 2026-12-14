package com.mlr.module.iot.service.video.platform;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO;
import com.mlr.module.iot.core.messagebus.core.IotMessageBus;
import com.mlr.module.iot.core.video.VideoPlatformCommand;
import com.mlr.module.iot.core.video.VideoPlatformEvent;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformChannelDO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformDO;
import com.mlr.module.iot.dal.mysql.video.platform.VideoPlatformChannelMapper;
import com.mlr.module.iot.dal.mysql.video.platform.VideoPlatformMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;
import com.mlr.module.iot.service.video.runtime.VideoZlmClient;

import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;

import java.util.*;
import java.util.function.Supplier;

/**
 * 级联向上级推流回归。
 *
 * <p>盯住三件事：没共享给上级的通道点不动、本地流没就绪不给上级假的 200、上级或本地任一侧断了都要收干净。
 */
class VideoPlatformRuntimeServiceTest {

    /** 内存版运行登记，替代 Redis。 */
    static class Store implements VideoRuntimeStore {
        final Map<String, VideoOperation> data = new LinkedHashMap<>();
        final Map<String, String> streams = new LinkedHashMap<>();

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

        public void bind(Binding binding) {}

        public Binding binding(Long deviceId) {
            java.util.Objects.requireNonNull(deviceId, "设备编号不能为空");
            return null;
        }

        public Collection<Binding> bindings() {
            return List.of();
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

    static final String SSRC = "0102030405";

    Store store;
    VideoRuntimeProperties props;
    VideoPlatformMapper platformMapper;
    VideoPlatformChannelMapper channelMapper;
    VideoPlatformService platforms;
    VideoRuntimeService runtime;
    com.mlr.module.iot.service.video.source.VideoStreamSourceService sources;
    com.mlr.module.iot.service.video.broadcast.VideoBroadcastService broadcasts;
    com.mlr.module.iot.service.video.organization.VideoOrganizationService organizations;
    VideoZlmClient media;
    VideoMediaServerService nodes;
    IotMessageBus bus;
    VideoPlatformRuntimeService service;
    VideoPlatformDO platform;
    VideoChannelDO shared;
    VideoMediaServerDO node;

    @BeforeEach
    void setup() {
        TenantContextHolder.setTenantId(1L);
        store = new Store();
        props = new VideoRuntimeProperties();
        props.setEnabled(true);
        props.setPlatformEnabled(true);
        props.setPlatformGatewayId("gateway");
        platformMapper = mock(VideoPlatformMapper.class);
        channelMapper = mock(VideoPlatformChannelMapper.class);
        platforms = mock(VideoPlatformService.class);
        runtime = mock(VideoRuntimeService.class);
        sources = mock(com.mlr.module.iot.service.video.source.VideoStreamSourceService.class);
        broadcasts = mock(com.mlr.module.iot.service.video.broadcast.VideoBroadcastService.class);
        organizations = mock(com.mlr.module.iot.service.video.organization.VideoOrganizationService.class);
        media = mock(VideoZlmClient.class);
        nodes = mock(VideoMediaServerService.class);
        bus = mock(IotMessageBus.class);
        platform =
                new VideoPlatformDO()
                        .setId(7L)
                        .setName("上级平台")
                        .setServerGbId("34020000002000000001")
                        .setServerGbDomain("3402000000")
                        .setServerHost("10.0.0.9")
                        .setServerPort(5060)
                        .setLocalGbId("34020000002000000002")
                        .setTransport("UDP")
                        .setEnabled(true);
        platform.setTenantId(1L);
        platform.setDeleted(false);
        shared =
                new VideoChannelDO()
                        .setId(3L)
                        .setDeviceId(2L)
                        .setSourceType("GB28181")
                        .setChannelType("CHANNEL")
                        .setSourceChannelId("34020000001320000001");
        shared.setTenantId(1L);
        node =
                new VideoMediaServerDO()
                        .setId(4L)
                        .setEnabled(true)
                        .setRtpEnabled(true)
                        .setSdpHost("10.0.0.2")
                        .setStreamHost("10.0.0.2");
        when(platformMapper.selectById(7L)).thenReturn(platform);
        when(channelMapper.selectByPlatformId(7L)).thenReturn(List.of());
        when(platforms.listSharedChannelDetails(7L)).thenReturn(List.of(shared));
        when(nodes.getMediaServer(4L)).thenReturn(node);
        service =
                new VideoPlatformRuntimeService(
                        props, store, platformMapper, channelMapper, platforms, runtime, sources,
                        broadcasts, organizations, media, nodes, bus);
    }

    @AfterEach
    void clear() {
        TenantContextHolder.clear();
    }

    /** 上级点播一个没共享给它的通道：明确回 404，并且绝不向设备取流。 */
    @Test
    void unsharedChannelIsRejectedWithoutPullingStream() {
        service.event(invite("34020000001320009999", "inv-1"));
        assertEquals(404, answers().get(0).getStatusCode());
        verifyNoInteractions(runtime, sources, media);
        assertTrue(service.cascadeOperations(7L).isEmpty());
    }

    /** 本地流还没就绪时只登记待发，不给上级一个收不到流的 200。 */
    @Test
    void pendingSendDoesNotAnswerBeforeMediaReady() {
        source("source-1", VideoOperation.State.STARTING);
        when(runtime.preview(any())).thenReturn(new VideoSessionRespVO().setId("source-1"));
        service.event(invite("34020000001320000001", "inv-1"));
        assertTrue(answers().isEmpty());
        assertEquals(1, service.cascadeOperations(7L).size());
        verifyNoInteractions(media);
    }

    /** 本地流就绪后才发流并应答 200，应答 SDP 用媒体节点返回的本地端口与上级要求的 SSRC。 */
    @Test
    void readySourceStartsSendAndAnswersWithLocalPort() {
        VideoOperation source = source("source-1", VideoOperation.State.STARTING);
        when(runtime.preview(any())).thenReturn(new VideoSessionRespVO().setId("source-1"));
        when(media.startSendRtp(node, "rtp", "rtp-stream", SSRC, "10.0.0.9", 40000, true))
                .thenReturn(50000);
        service.event(invite("34020000001320000001", "inv-1"));
        source.setState(VideoOperation.State.READY);
        store.save(source);

        service.driveSend(service.cascadeOperations(7L).get(0));

        verify(media).startSendRtp(node, "rtp", "rtp-stream", SSRC, "10.0.0.9", 40000, true);
        VideoPlatformCommand answer = answers().get(0);
        assertEquals(200, answer.getStatusCode());
        assertEquals("inv-1", answer.getInviteId());
        assertTrue(answer.getSdp().contains("m=video 50000 RTP/AVP 96"), answer.getSdp());
        assertTrue(answer.getSdp().contains("y=" + SSRC), answer.getSdp());
        assertTrue(answer.getSdp().contains("a=sendonly"), answer.getSdp());
        assertTrue(answer.getSdp().contains("c=IN IP4 10.0.0.2"), answer.getSdp());
        assertEquals(VideoOperation.State.READY, service.cascadeOperations(7L).get(0).getState());
    }

    /** 本地一直取不到流：到点回 503，登记转失败，不留着让上级空等。 */
    @Test
    void timedOutSourceAnswersFailure() {
        source("source-1", VideoOperation.State.STARTING);
        when(runtime.preview(any())).thenReturn(new VideoSessionRespVO().setId("source-1"));
        service.event(invite("34020000001320000001", "inv-1"));
        VideoOperation cascade = service.cascadeOperations(7L).get(0);
        cascade.setDeadline(System.currentTimeMillis() - 1);
        store.save(cascade);

        service.driveSend(cascade);

        assertEquals(503, answers().get(0).getStatusCode());
        assertEquals(VideoOperation.State.FAILED, store.get(cascade.getId()).getState());
        verify(runtime).releaseSystemUse("source-1");
        verify(media, never())
                .startSendRtp(any(), anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean());
    }

    /** 发流失败必须释放来源持有，允许最后使用者退出后的空闲回收。 */
    @Test
    void failedSendReleasesSourceHolder() {
        VideoOperation source = source("source-1", VideoOperation.State.STARTING);
        when(runtime.preview(any())).thenReturn(new VideoSessionRespVO().setId("source-1"));
        service.event(invite("34020000001320000001", "inv-1"));
        VideoOperation cascade = service.cascadeOperations(7L).get(0);
        source.setState(VideoOperation.State.READY);
        when(media.startSendRtp(any(), anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean()))
                .thenThrow(new IllegalStateException("媒体发流失败"));
        service.driveSend(cascade);
        assertEquals(VideoOperation.State.FAILED, cascade.getState());
        verify(runtime).releaseSystemUse("source-1");
    }

    /** 已在发流时本地流断了：主动给上级发 BYE 并停发，不留下只有上级以为还在的会话。 */
    @Test
    void lostSourceSendsByeToUpperPlatform() {
        VideoOperation cascade = cascade("inv-1", SSRC, "source-1");
        store.remove("source-1");

        service.driveSend(cascade);

        assertEquals(
                VideoPlatformCommand.Type.BYE,
                commands().stream()
                        .filter(item -> item.getType() == VideoPlatformCommand.Type.BYE)
                        .findFirst()
                        .orElseThrow()
                        .getType());
        verify(media).stopSendRtp(node, "rtp", "rtp-stream", SSRC);
        assertTrue(service.cascadeOperations(7L).isEmpty());
    }

    /** 上级结束其中一路：只停它指名的那一路，其余通道的推流照常。 */
    @Test
    void upperByeStopsOnlyTheNamedStream() {
        cascade("inv-1", SSRC, "source-1");
        cascade("inv-2", "0506070809", "source-2");

        service.event(
                new VideoPlatformEvent()
                        .setType(VideoPlatformEvent.Type.BYE)
                        .setPlatformId(7L)
                        .setInviteId("inv-1"));

        verify(media).stopSendRtp(node, "rtp", "rtp-stream", SSRC);
        verify(media, never()).stopSendRtp(node, "rtp", "rtp-stream", "0506070809");
        List<VideoOperation> rest = service.cascadeOperations(7L);
        assertEquals(1, rest.size());
        assertEquals("inv-2", rest.get(0).getInviteId());
    }

    /** 上级没带请求标识的 CANCEL：停该平台全部推流，不留下没人认领的发送。 */
    @Test
    void cancelWithoutInviteIdStopsEveryStream() {
        cascade("inv-1", SSRC, "source-1");
        cascade("inv-2", "0506070809", "source-2");

        service.event(
                new VideoPlatformEvent()
                        .setType(VideoPlatformEvent.Type.CANCEL)
                        .setPlatformId(7L));

        verify(media).stopSendRtp(node, "rtp", "rtp-stream", SSRC);
        verify(media).stopSendRtp(node, "rtp", "rtp-stream", "0506070809");
        assertTrue(service.cascadeOperations(7L).isEmpty());
    }

    /** 上级点播回放：按时间段向设备取流，不当成实时流。 */
    @Test
    void playbackInviteTakesHistoryFromDevice() {
        source("source-1", VideoOperation.State.STARTING);
        when(runtime.playback(any())).thenReturn(new VideoSessionRespVO().setId("source-1"));
        service.event(invite("34020000001320000001", "inv-1")
                .setSessionType("Playback")
                .setStartTime("2026-09-20T08:00:00")
                .setEndTime("2026-09-20T09:00:00"));
        verify(runtime).playback(any());
        verify(runtime, never()).preview(any());
        assertEquals(1, service.cascadeOperations(7L).size());
    }

    /** 上级点播回放却不给时间段：取不了流，明确回 503，不静默当实时流放行。 */
    @Test
    void playbackInviteWithoutTimeRangeFails() {
        service.event(invite("34020000001320000001", "inv-1").setSessionType("Playback"));
        assertEquals(503, answers().get(0).getStatusCode());
        verify(runtime, never()).preview(any());
    }

    /** 不认识的会话类型：明确回 488。 */
    @Test
    void unknownSessionTypeIsRejected() {
        service.event(invite("34020000001320000001", "inv-1").setSessionType("Unknown"));
        assertEquals(488, answers().get(0).getStatusCode());
        verifyNoInteractions(runtime, sources, media);
    }

    /** 上级要对设备喊话：平台开收流端口收上级音频，应答里给出收流地址。 */
    @Test
    void upperBroadcastOpensReceivePort() {
        when(nodes.chooseMediaServer(null)).thenReturn(node);
        when(media.open(eq(node), anyString(), anyString(), eq("UDP"))).thenReturn(30000);

        service.event(invite("34020000001320000001", "inv-1").setSessionType("Broadcast"));

        VideoPlatformCommand answer = answers().get(0);
        assertEquals(200, answer.getStatusCode());
        assertTrue(answer.getSdp().contains("m=audio 30000 RTP/AVP 8"), answer.getSdp());
        assertTrue(answer.getSdp().contains("a=recvonly"), answer.getSdp());
        assertEquals(1, service.receiveOperations(7L).size());
        // 上级流还没到，先别打扰设备。
        verifyNoInteractions(broadcasts);
    }

    /** 共享关系上配了对外编码时，上级只能用那个编码点播，原始编码不认。 */
    @Test
    void customGbIdReplacesOriginalCodeForInvite() {
        VideoPlatformChannelDO override =
                new VideoPlatformChannelDO()
                        .setPlatformId(7L)
                        .setChannelId(3L)
                        .setCustomGbId("34020000001320008888");
        when(channelMapper.selectByPlatformId(7L)).thenReturn(List.of(override));
        source("source-1", VideoOperation.State.STARTING);
        when(runtime.preview(any())).thenReturn(new VideoSessionRespVO().setId("source-1"));

        service.event(invite("34020000001320000001", "inv-1"));
        assertEquals(404, answers().get(0).getStatusCode());

        service.event(invite("34020000001320008888", "inv-2"));
        assertEquals(1, service.cascadeOperations(7L).size());
    }

    /** 发流成功后不再按「操作超时」收敛：否则巡检会在 30 秒后把正在发的流判成超时失败。 */
    @Test
    void readySendIsNotLimitedByOperationTimeout() {
        VideoOperation source = source("source-1", VideoOperation.State.STARTING);
        when(runtime.preview(any())).thenReturn(new VideoSessionRespVO().setId("source-1"));
        when(media.startSendRtp(node, "rtp", "rtp-stream", SSRC, "10.0.0.9", 40000, true))
                .thenReturn(50000);
        service.event(invite("34020000001320000001", "inv-1"));
        source.setState(VideoOperation.State.READY);
        store.save(source);
        long before = service.cascadeOperations(7L).get(0).getDeadline();

        service.driveSend(service.cascadeOperations(7L).get(0));

        assertTrue(
                service.cascadeOperations(7L).get(0).getDeadline() > before,
                "就绪后期限必须放开，不能停在受理时的操作超时上");
    }

    /** 推流通道共享给上级：直接发那路推流，不去向设备取流。 */
    @Test
    void pushChannelIsSentWithoutDeviceInvite() {
        VideoChannelDO push =
                new VideoChannelDO()
                        .setId(8L)
                        .setSourceType("PUSH")
                        .setSourceId(5L)
                        .setChannelType("CHANNEL")
                        .setSourceChannelId("34020000001320000002");
        push.setTenantId(1L);
        when(platforms.listSharedChannelDetails(7L)).thenReturn(List.of(push));

        var entity = new com.mlr.module.iot.dal.dataobject.video.source.VideoStreamPushDO();
        entity.setId(5L);
        entity.setApp("live");
        entity.setStream("gate");
        entity.setMediaServerId(4L);
        when(sources.getStreamPush(5L)).thenReturn(entity);
        when(media.streamExists(node, "live", "gate")).thenReturn(true);
        when(media.startSendRtp(node, "live", "gate", SSRC, "10.0.0.9", 40000, true))
                .thenReturn(50000);

        service.event(invite("34020000001320000002", "inv-1"));

        verify(runtime, never()).preview(any());
        verify(sources).prepareForCascade("PUSH", 5L);
        verify(sources, never()).play(anyString(), anyLong());
        verify(media).startSendRtp(node, "live", "gate", SSRC, "10.0.0.9", 40000, true);
        assertEquals(200, answers().get(0).getStatusCode());
    }

    /**
     * 收上级音频必须登记流占用。
     *
     * <p>媒体节点的到流回调只带 app 与流名，平台靠流名反查是哪一路会话。占不上就等于这路流没人认领：
     * 上级的音频到了也推不给设备，30 秒后被当成超时收掉——而应答早就给了 200，上级以为一切正常。
     */
    @Test
    void upperBroadcastClaimsStreamSoMediaCallbackCanLocateSession() {
        when(nodes.chooseMediaServer(null)).thenReturn(node);
        when(media.open(eq(node), anyString(), anyString(), eq("UDP"))).thenReturn(30000);

        service.event(invite("34020000001320000001", "inv-1").setSessionType("Broadcast"));

        VideoOperation receive = service.receiveOperations(7L).get(0);
        assertEquals("platform-7-3", receive.getStream());
        assertEquals(receive.getId(), store.streamOwner(receive.getStream()));
    }

    /** 同一通道已经在收上级音频时再来一次：回 486，不再开第二个收流端口。 */
    @Test
    void duplicateBroadcastInviteIsRejectedWhileReceiving() {
        when(nodes.chooseMediaServer(null)).thenReturn(node);
        when(media.open(eq(node), anyString(), anyString(), eq("UDP"))).thenReturn(30000);
        service.event(invite("34020000001320000001", "inv-1").setSessionType("Broadcast"));

        service.event(invite("34020000001320000001", "inv-2").setSessionType("Broadcast"));

        assertEquals(486, answers().get(1).getStatusCode());
        assertEquals(1, service.receiveOperations(7L).size());
        verify(media, times(1)).open(eq(node), anyString(), anyString(), eq("UDP"));
    }

    /** 收流端口开不出来要把流名还回去，否则这个通道以后再也收不了上级广播。 */
    @Test
    void failedReceivePortReleasesStreamClaim() {
        when(nodes.chooseMediaServer(null)).thenReturn(node);
        when(media.open(eq(node), anyString(), anyString(), eq("UDP")))
                .thenThrow(new IllegalStateException("媒体节点不可用"));

        service.event(invite("34020000001320000001", "inv-1").setSessionType("Broadcast"));

        assertEquals(503, answers().get(0).getStatusCode());
        assertNull(store.streamOwner("platform-7-3"));
    }

    /** 上级音频到了才转给设备，并记住设备侧那一路，供结束时停止。 */
    @Test
    void arrivedUpperAudioIsForwardedToDeviceAndRemembered() {
        VideoOperation receive = receiving();
        when(broadcasts.broadcastFromStream(3L, 4L, "rtp", "platform-7-3"))
                .thenReturn(new VideoTaskRespVO().setRequestId("device-broadcast-1"));
        receive.setState(VideoOperation.State.READY);
        store.save(receive);

        service.driveReceive(receive);

        verify(broadcasts).broadcastFromStream(3L, 4L, "rtp", "platform-7-3");
        assertEquals("device-broadcast-1", receive.getSourceSessionId());
        assertTrue(receive.isMediaForwarded());
    }

    /** 上级结束广播时设备侧那一路也要停，否则设备会一直在放。 */
    @Test
    void upperByeStopsDeviceSideBroadcast() {
        VideoOperation receive = receiving();
        receive.setSourceSessionId("device-broadcast-1");
        receive.setState(VideoOperation.State.READY);
        store.save(receive);

        service.event(
                new VideoPlatformEvent()
                        .setType(VideoPlatformEvent.Type.BYE)
                        .setPlatformId(7L)
                        .setInviteId("inv-1"));

        verify(broadcasts).stop("device-broadcast-1");
        assertTrue(service.receiveOperations(7L).isEmpty());
    }

    /** 上级结束的是别的那一路时，本路收流照旧。 */
    @Test
    void upperByeForAnotherStreamKeepsReceiving() {
        VideoOperation receive = receiving();
        receive.setSourceSessionId("device-broadcast-1");
        store.save(receive);

        service.event(
                new VideoPlatformEvent()
                        .setType(VideoPlatformEvent.Type.BYE)
                        .setPlatformId(7L)
                        .setInviteId("inv-9"));

        verify(broadcasts, never()).stop(anyString());
        assertEquals(1, service.receiveOperations(7L).size());
    }

    /** 造一路已经开好端口的上级广播收流。 */
    private VideoOperation receiving() {
        when(nodes.chooseMediaServer(null)).thenReturn(node);
        when(media.open(eq(node), anyString(), anyString(), eq("UDP"))).thenReturn(30000);
        service.event(invite("34020000001320000001", "inv-1").setSessionType("Broadcast"));
        return service.receiveOperations(7L).get(0);
    }

    /**
     * 媒体节点停发时必须主动告诉上级。
     *
     * <p>发流可能因为对端不可达、网络中断或节点内部错误停掉，这条链路上没有任何信令会回到平台。
     * 不发 BYE 的话，上级会一直挂着一路收不到的流，平台页面还显示「正在推流」。
     */
    @Test
    void mediaSendStoppedNotifiesUpperPlatform() {
        cascade("inv-1", SSRC, "source-1");
        cascade("inv-2", "0506070809", "source-2");

        // 媒体节点的停发回调只带应用名与流名、不带 SSRC，所以同一路本地流上的发送会一起收敛。
        // 这是回调本身的粒度限制，不是判据写宽了。
        assertEquals(2, service.sendRtpStopped(4L, "rtp", "rtp-stream"));

        List<VideoPlatformCommand> byes =
                commands().stream()
                        .filter(item -> item.getType() == VideoPlatformCommand.Type.BYE)
                        .toList();
        assertEquals(2, byes.size(), "两路都用同一路本地流，都该收到 BYE");
        assertTrue(service.cascadeOperations(7L).isEmpty());
        // 媒体节点已经停了，不能再让它停一次。
        verify(media, never()).stopSendRtp(any(), anyString(), anyString(), anyString());
    }

    /** 停的是别的节点或别的流时，本路推流不受影响。 */
    @Test
    void mediaSendStoppedIgnoresOtherStreams() {
        cascade("inv-1", SSRC, "source-1");

        assertEquals(0, service.sendRtpStopped(4L, "rtp", "another-stream"));
        assertEquals(0, service.sendRtpStopped(99L, "rtp", "rtp-stream"));

        assertEquals(1, service.cascadeOperations(7L).size());
    }

    private VideoPlatformEvent invite(String targetGbId, String inviteId) {
        return new VideoPlatformEvent()
                .setType(VideoPlatformEvent.Type.INVITE)
                .setPlatformId(7L)
                .setInviteId(inviteId)
                .setTargetGbId(targetGbId)
                .setRtpHost("10.0.0.9")
                .setRtpPort(40000)
                .setSsrc(SSRC)
                .setStreamMode("UDP");
    }

    /** 造一路本地取流会话。 */
    private VideoOperation source(String id, VideoOperation.State state) {
        VideoOperation source = new VideoOperation();
        source.setId(id);
        source.setTenantId(1L);
        source.setKind(VideoOperation.Kind.PREVIEW);
        source.setState(state);
        source.setStream("rtp-stream");
        source.setMediaServerId(4L);
        store.save(source);
        return source;
    }

    /** 造一路已在发送的级联推流。 */
    private VideoOperation cascade(String inviteId, String ssrc, String sourceId) {
        source(sourceId, VideoOperation.State.READY);
        VideoOperation cascade = new VideoOperation();
        cascade.setId("cascade-" + inviteId);
        cascade.setTenantId(1L);
        cascade.setKind(VideoOperation.Kind.CASCADE_SEND);
        cascade.setState(VideoOperation.State.READY);
        cascade.setPlatformId(7L);
        cascade.setInviteId(inviteId);
        cascade.setChannelId(3L);
        cascade.setSourceSessionId(sourceId);
        cascade.setStream("rtp-stream");
        cascade.setMediaServerId(4L);
        cascade.setRemoteHost("10.0.0.9");
        cascade.setRemotePort(40000);
        cascade.setRemoteSsrc(ssrc);
        cascade.setRemoteUdp(true);
        store.save(cascade);
        return cascade;
    }

    private List<VideoPlatformCommand> commands() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(bus, atLeast(0)).post(anyString(), captor.capture());
        return captor.getAllValues().stream()
                .filter(VideoPlatformCommand.class::isInstance)
                .map(VideoPlatformCommand.class::cast)
                .toList();
    }

    private List<VideoPlatformCommand> answers() {
        return commands().stream()
                .filter(item -> item.getType() == VideoPlatformCommand.Type.INVITE_ANSWER)
                .toList();
    }
}
