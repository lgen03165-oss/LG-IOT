package com.mlr.module.iot.service.video.runtime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoRuntimeReqVO;
import com.mlr.module.iot.core.messagebus.core.IotMessageBus;
import com.mlr.module.iot.core.video.*;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.device.VideoDeviceService;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;

import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;

/** 状态机回归：信令接收不能冒充媒体就绪，失败必须释放。 */
class VideoRuntimeServiceTest {
    static class Store implements VideoRuntimeStore {
        Map<String, VideoOperation> data = new HashMap<>();
        Map<String, String> streams = new HashMap<>();
        Binding binding;
        int saves;
        Runnable beforeStreamRelease = () -> {};
        Runnable beforeReadOperations = () -> {};
        java.util.function.Consumer<VideoOperation> beforeSave = op -> {};
        final Map<String, java.util.concurrent.locks.ReentrantLock> locks = new java.util.concurrent.ConcurrentHashMap<>();

        public String claimStream(String streamName, String operationId) {
            return streams.putIfAbsent(streamName, operationId) == null
                    ? operationId
                    : streams.get(streamName);
        }

        public String streamOwner(String streamName) {
            return streams.get(streamName);
        }

        public void releaseStream(String streamName, String operationId) {
            beforeStreamRelease.run();
            streams.remove(streamName, operationId);
        }

        public VideoOperation get(String id) {
            return data.get(id);
        }

        public void save(VideoOperation op) {
            beforeSave.accept(op);
            saves++;
            data.put(op.getId(), op);
        }

        public void remove(String id) {
            data.remove(id);
        }

        public Collection<VideoOperation> operations() {
            beforeReadOperations.run();
            return new ArrayList<>(data.values());
        }

        public <T> T locked(String id, Supplier<T> action) {
            var lock = locks.computeIfAbsent(id, key -> new java.util.concurrent.locks.ReentrantLock());
            lock.lock();
            try { return action.get(); } finally { lock.unlock(); }
        }

        public void bind(Binding value) {
            binding = value;
        }

        public Binding binding(Long id) {
            java.util.Objects.requireNonNull(id, "设备编号不能为空");
            return binding;
        }

        public Collection<Binding> bindings() {
            return binding == null ? List.of() : List.of(binding);
        }

        final Map<String, java.util.List<Long>> momentSeries = new HashMap<>();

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

        public void unbind(Long id) {
            java.util.Objects.requireNonNull(id, "设备编号不能为空");
            binding = null;
        }
    }

    /** 实时流名沿用「设备国标编码_通道编码」，媒体回调按流名定位会话。 */
    static final String LIVE_STREAM = "34020000001110000001_34020000001320000001";

    /** 设备目录里的音频输出口不可走视频预览或观看租约。 */
    @Test
    void audioOutputIsRejectedBeforeVideoPreviewStarts() {
        configuredChannel.setSourceChannelId("34020000001370000050").setName("AudioOut1");
        var request = new VideoRuntimeReqVO().setChannelId(3L);

        assertEquals("该通道仅支持音频输出",
                assertThrows(ServiceException.class, () -> service.preview(request)).getMessage());
        assertEquals("该通道仅支持音频输出",
                assertThrows(ServiceException.class, () -> service.acquireViewer(3L, "page", "request", 10L))
                        .getMessage());
        verifyNoInteractions(zlm, bus);
        assertTrue(store.operations().isEmpty());
    }

    @Test
    void ssrcReclaimOnlyReleasesConfirmedLocalSessions() {
        props.setRealm("4101050000");
        var active = ssrcOperation("active", "0105000001", VideoOperation.State.READY, true);
        var stale = ssrcOperation("stale", "0105000002", VideoOperation.State.FAILED, true);
        var unavailable = ssrcOperation("unavailable", "1105000003", VideoOperation.State.STOPPING, true);
        var retained = ssrcOperation("retained", "1105000004", VideoOperation.State.STOPPED, false);
        var replaced = ssrcOperation("replaced", "0105000001", VideoOperation.State.FAILED, true);
        var external = ssrcOperation("external", "0105000005", VideoOperation.State.STOPPING, true);
        external.setKind(VideoOperation.Kind.THIRD_PARTY);
        external.setRtpRequested(true);
        stale.setRtpRequested(true);
        unavailable.setRtpRequested(true);
        replaced.setRtpRequested(true);
        replaced.setStream("active");
        doThrow(new IllegalStateException("媒体节点不可达")).when(zlm).close(node, "unavailable");

        var before = service.getSsrcUsage();
        assertEquals(1, before.live().active());
        assertEquals(2, before.live().pending());
        assertEquals(9997, before.live().available());
        assertEquals(1, before.playback().pending());
        assertEquals(9999, before.playback().available());

        var result = service.reclaimSsrc();
        assertEquals(1, result.reclaimedSessions());
        assertEquals(9998, result.usage().live().available());
        assertEquals(1, result.usage().playback().pending());
        assertFalse(stale.isCleanupRequired());
        assertTrue(unavailable.isCleanupRequired());
        assertTrue(replaced.isCleanupRequired());
        assertEquals(VideoOperation.State.READY, active.getState());
        assertSame(retained, store.get("retained"));
        verify(zlm, never()).close(node, "active");
        verify(zlm, never()).close(node, "external");
    }

    /** 登记一个使用平台号码段的测试会话。 */
    private VideoOperation ssrcOperation(String id, String ssrc, VideoOperation.State state, boolean cleanup) {
        var op = new VideoOperation();
        op.setId(id);
        op.setTenantId(1L);
        op.setKind(ssrc.startsWith("1") ? VideoOperation.Kind.PLAYBACK : VideoOperation.Kind.PREVIEW);
        op.setMediaServerId(4L);
        op.setStream(id);
        op.setSsrc(ssrc);
        op.setState(state);
        op.setCleanupRequired(cleanup);
        store.save(op);
        store.claimStream(id, id);
        return op;
    }

    Store store;
    VideoRuntimeProperties props;
    VideoRuntimeService service;
    VideoChannelDO configuredChannel;
    VideoDeviceDO configuredDevice;
    IotMessageBus bus;
    VideoZlmClient zlm;
    VideoMediaServerDO node;
    com.mlr.module.iot.service.video.record.VideoRecordService records;
    com.mlr.framework.common.biz.system.permission.PermissionCommonApi permissions;
    com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper channelMapper;

    @BeforeEach
    void setup() {
        TenantContextHolder.setTenantId(1L);
        store = new Store();
        props = new VideoRuntimeProperties();
        props.setEnabled(true);
        props.setHookBaseUrl("http://127.0.0.1:48191");
        props.setGatewaySecret("01234567890123456789012345678901");
        props.setHookSecret("01234567890123456789012345678901");
        var devices = mock(VideoDeviceService.class);
        var channels = mock(VideoChannelService.class);
        var nodes = mock(VideoMediaServerService.class);
        VideoDeviceDO device =
                new VideoDeviceDO()
                        .setId(2L)
                        .setGbDeviceId("34020000001110000001")
                        .setMediaServerId(4L)
                        .setStreamMode("UDP");
        device.setTenantId(1L);
        configuredDevice = device;
        VideoChannelDO channel =
                new VideoChannelDO()
                        .setId(3L)
                        .setDeviceId(2L)
                        .setSourceType("GB28181")
                        .setChannelType("CHANNEL")
                        .setSourceChannelId("34020000001320000001");
        channel.setTenantId(1L);
        configuredChannel = channel;
        node =
                new VideoMediaServerDO()
                        .setId(4L)
                        .setEnabled(true)
                        .setRtpEnabled(true)
                        .setApiHost("127.0.0.1")
                        .setSdpHost("127.0.0.1")
                        .setStreamHost("127.0.0.1")
                        .setRtspPort(554)
                        .setRtmpPort(1935)
                        .setHttpPort(8080);
        when(devices.getDevice(2L)).thenReturn(device);
        when(channels.getChannel(3L)).thenReturn(channel);
        when(nodes.getMediaServer(4L)).thenReturn(node);
        when(nodes.chooseMediaServer(4L)).thenReturn(node);
        store.bind(
                new VideoRuntimeStore.Binding(
                        2L,
                        1L,
                        "gateway",
                        System.currentTimeMillis() + 60000,
                        "registration",
                        "UDP",
                        "127.0.0.1",
                        5060));
        bus = mock(IotMessageBus.class);
        zlm = mock(VideoZlmClient.class);
        when(zlm.open(any(), anyString(), anyString(), anyString())).thenReturn(30000);
        records = mock(com.mlr.module.iot.service.video.record.VideoRecordService.class);
        permissions = mock(com.mlr.framework.common.biz.system.permission.PermissionCommonApi.class);
        when(permissions.hasAnyPermissions(anyLong(), any()))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(true));
        channelMapper = mock(com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper.class);
        when(channelMapper.selectById(3L)).thenReturn(configuredChannel);
        service =
                new VideoRuntimeService(
                        props, store, devices, channels, nodes, bus, zlm, records,
                        mock(com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper.class),
                        channelMapper);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "permissions", permissions);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "recordTasks",
                mock(com.mlr.module.iot.service.video.recordtask.VideoRecordTaskService.class));
    }

    @Test
    void talkUsesIndependentLiveStreamWithoutRecordingTimes() {
        var response = service.talk(new VideoRuntimeReqVO().setChannelId(3L));
        var operation = store.get(response.getId());
        assertEquals(VideoOperation.Kind.TALK, operation.getKind());
        assertTrue(operation.getStream().startsWith(LIVE_STREAM + "_talk_"));
        assertNotEquals(LIVE_STREAM, operation.getStream());
        ArgumentCaptor<VideoSipCommand> command = ArgumentCaptor.forClass(VideoSipCommand.class);
        verify(bus).post(anyString(), command.capture());
        assertEquals(VideoSipCommand.Type.TALK, command.getValue().getType());
        assertNull(command.getValue().getStartTime());
        assertNull(command.getValue().getEndTime());
    }

    @Test
    void separateAudioOutputUsesSameDeviceSpeakerAndDoesNotWaitForSpeakerPush() {
        var channels = (VideoChannelService) org.springframework.test.util.ReflectionTestUtils.getField(service, "channels");
        when(channels.getChannel(9L)).thenReturn(new VideoChannelDO().setId(9L).setDeviceId(2L).setOnline(true).setModel("AudioOut").setSourceChannelId("34020000001370000001"));
        props.getTalkAudioOutputChannels().put(3L, 9L);
        configuredDevice.setIp("127.0.0.1");
        var session = service.talk(new VideoRuntimeReqVO().setChannelId(3L));
        var operation = store.get(session.getId());
        assertEquals(3L, operation.getChannelId());
        assertEquals("34020000001370000001", operation.getGbChannelId());
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration").setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setRequestId(session.getId()).setType(VideoGatewayEvent.Type.SIP_ACCEPTED).setRtpHost("127.0.0.1").setRtpPort(15066));
        assertEquals(VideoOperation.State.READY, store.get(session.getId()).getState());
        assertTrue(store.get(session.getId()).getPlayUrls().isEmpty());
        service.rtpTimeoutHook(props.getHookSecret(), node.getId(), operation.getStream());
        assertEquals(VideoOperation.State.READY, store.get(session.getId()).getState());
    }

    @Test
    void separateAudioOutputCannotPointAtAnotherDevice() {
        var channels = (VideoChannelService) org.springframework.test.util.ReflectionTestUtils.getField(service, "channels");
        when(channels.getChannel(9L)).thenReturn(new VideoChannelDO().setId(9L).setDeviceId(99L).setOnline(true).setModel("AudioOut"));
        props.getTalkAudioOutputChannels().put(3L, 9L);
        assertThrows(ServiceException.class, () -> service.talk(new VideoRuntimeReqVO().setChannelId(3L)));
        verifyNoInteractions(bus, zlm);
    }

    @Test void stoppedPhoneSourceDoesNotHoldSpeakerForever() {
        var op = new VideoOperation().setId("expired-phone").setTenantId(1L).setDeviceId(2L).setMediaServerId(4L)
                .setKind(VideoOperation.Kind.TALK).setState(VideoOperation.State.STOPPING).setStream("talk-test")
                .setMobileTalkStream("mic-test").setRemoteSsrc("12345").setRtpClosed(true).setByeConfirmed(true).setCleanupRequired(true).setDeadline(Long.MAX_VALUE);
        store.save(op);
        doThrow(new IllegalStateException("来源已关闭")).when(zlm).stopSendRtp(any(), eq("app-talk"), eq("mic-test"), anyString());
        doThrow(new IllegalStateException("来源已关闭")).when(zlm).closeStream(any(), eq("app-talk"), eq("mic-test"));
        when(zlm.sourceAbsent(any(), eq("app-talk"), eq("mic-test"))).thenReturn(true);
        service.sweep();
        assertEquals(VideoOperation.State.STOPPED, store.get(op.getId()).getState());
        assertFalse(op.isCleanupRequired()); assertTrue(op.isMobileTalkClosed()); assertNull(op.getRemoteSsrc());
    }
    @Test void microphoneStoppedHookMatchesPhoneSourceInsteadOfSpeakerStream() {
        var op = new VideoOperation().setId("phone-hook").setTenantId(1L).setDeviceId(2L).setMediaServerId(4L)
                .setKind(VideoOperation.Kind.TALK).setState(VideoOperation.State.READY).setStream("speaker-stream")
                .setMobileTalkStream("mic-phone-hook").setRemoteSsrc("12345").setRtpClosed(true).setByeConfirmed(true).setCleanupRequired(true).setDeadline(Long.MAX_VALUE);
        store.save(op);
        assertEquals(0, service.sendRtpStoppedHook(props.getHookSecret(), 4L, "rtp", "speaker-stream"));
        assertEquals(1, service.sendRtpStoppedHook(props.getHookSecret(), 4L, "app-talk", "mic-phone-hook"));
        assertEquals(VideoOperation.State.STOPPED, op.getState()); assertNull(op.getRemoteSsrc()); assertFalse(op.isCleanupRequired());
    }

    @Test void unreachableNodeCannotPretendPhoneSourceWasReleased() {
        var op = new VideoOperation().setId("unknown-phone").setTenantId(1L).setDeviceId(2L).setMediaServerId(4L)
                .setKind(VideoOperation.Kind.TALK).setState(VideoOperation.State.STOPPING).setStream("talk-test")
                .setMobileTalkStream("mic-test").setRemoteSsrc("12345").setRtpClosed(true).setByeConfirmed(true).setCleanupRequired(true).setDeadline(Long.MAX_VALUE);
        store.save(op);
        doThrow(new IllegalStateException("节点不通")).when(zlm).stopSendRtp(any(), eq("app-talk"), eq("mic-test"), anyString());
        doThrow(new IllegalStateException("节点不通")).when(zlm).closeStream(any(), eq("app-talk"), eq("mic-test"));
        when(zlm.sourceAbsent(any(), eq("app-talk"), eq("mic-test"))).thenThrow(new IllegalStateException("节点不通"));
        service.sweep();
        assertEquals(VideoOperation.State.STOPPING, op.getState()); assertTrue(op.isCleanupRequired()); assertFalse(op.isMobileTalkClosed());
    }

    @Test
    void mobileControlsRequireVerifiedResourceInsteadOfCatalogTypeAlone() {
        var controller = new com.mlr.module.iot.controller.admin.video.channel.VideoChannelController();
        var channels = mock(VideoChannelService.class);
        when(channels.getChannel(3L)).thenReturn(configuredChannel);
        configuredChannel.setPtzType(1).setHasAudio(true).setEnableBroadcast(true);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "service", channels);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "runtimeProperties", props);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "snapshotAccess",
                mock(com.mlr.module.iot.service.video.snapshot.VideoSnapshotAccess.class));
        assertFalse(controller.get(3L).getCheckedData().getAppPtzSupported());
        assertFalse(controller.get(3L).getCheckedData().getAppTalkSupported());
        props.getMobilePtzVerifiedChannels().add(3L);
        props.getMobileTalkVerifiedResources().put(3L, "verified-speaker");
        assertTrue(controller.get(3L).getCheckedData().getAppPtzSupported());
        assertTrue(controller.get(3L).getCheckedData().getAppTalkSupported());
        configuredChannel.setPtzType(0).setHasAudio(false);
        assertTrue(controller.get(3L).getCheckedData().getAppPtzSupported(), "设备未上报类型不能抹去已实测的云台能力");
        assertFalse(controller.get(3L).getCheckedData().getAppTalkSupported());
        configuredChannel.setPtzType(null);
        assertTrue(controller.get(3L).getCheckedData().getAppPtzSupported());
        props.getMobilePtzVerifiedChannels().clear();
        assertFalse(controller.get(3L).getCheckedData().getAppPtzSupported());
        props.getMobilePtzVerifiedChannels().add(3L);
        configuredChannel.setPtzType(3);
        assertFalse(controller.get(3L).getCheckedData().getAppPtzSupported(), "明确上报固定摄像头时仍不可控制");
    }

    @Test
    void disabledRecordTasksStillAllowsPreviewWithoutLedgerAccess() {
        props.setRecordTasksEnabled(false);
        var tasks = mock(com.mlr.module.iot.service.video.recordtask.VideoRecordTaskService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "recordTasks", tasks);
        var result = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        assertNotNull(result.getId());
        verify(zlm).open(any(), anyString(), anyString(), anyString());
        verify(bus).post(anyString(), any(VideoSipCommand.class));
        verifyNoInteractions(tasks);
    }

    /** 默认配置必须贯通到真实信令命令，不能只保存页面字段。 */
    @Test
    void configuredDefaultStreamReachesInviteCommand() {
        configuredChannel.setStreamIdentification("stream:1");
        service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        ArgumentCaptor<VideoSipCommand> command = ArgumentCaptor.forClass(VideoSipCommand.class);
        verify(bus).post(anyString(), command.capture());
        assertEquals("stream:1", command.getValue().getStreamIdentification());
    }

    /** 未验证能力时拒绝明确码流，不占端口、不发设备信令。 */
    @Test
    void unverifiedStreamRequestIsRejectedBeforeMediaAllocation() {
        configuredChannel.setStreamIdentification("streamnumber:0");
        assertThrows(ServiceException.class,
                () -> service.preview(new VideoRuntimeReqVO().setChannelId(3L).setStreamProfile("SUB")));
        verifyNoInteractions(zlm, bus);
    }

    /** 主子码流各自复用，不能把明确请求静默复用到另一档位。 */
    @Test
    void verifiedMainAndSubStreamsHaveIndependentReuseKeys() {
        configuredChannel.setStreamIdentification("streamnumber:0");
        props.getDualStreamVerifiedChannels().add("1:3");
        var main = service.preview(new VideoRuntimeReqVO().setChannelId(3L).setStreamProfile("MAIN"));
        var sub = service.preview(new VideoRuntimeReqVO().setChannelId(3L).setStreamProfile("SUB"));
        assertNotEquals(main.getId(), sub.getId());
        assertNotEquals(store.get(main.getId()).getStream(), store.get(sub.getId()).getStream());
        assertEquals(main.getId(), service.preview(
                new VideoRuntimeReqVO().setChannelId(3L).setStreamProfile("MAIN")).getId());
        ArgumentCaptor<VideoSipCommand> commands = ArgumentCaptor.forClass(VideoSipCommand.class);
        verify(bus, times(2)).post(anyString(), commands.capture());
        assertEquals(java.util.List.of("streamnumber:0", "streamnumber:1"),
                commands.getAllValues().stream().map(VideoSipCommand::getStreamIdentification).toList());
    }

    /** 页面子流不能改变手动录像的稳定默认档位。 */
    @Test
    void manualRecordingDoesNotFollowNonDefaultViewerStream() {
        configuredChannel.setStreamIdentification("stream:0");
        props.getDualStreamVerifiedChannels().add("1:3");
        var sub = service.preview(new VideoRuntimeReqVO().setChannelId(3L).setStreamProfile("SUB"));
        store.get(sub.getId()).setState(VideoOperation.State.READY);
        assertThrows(ServiceException.class, () -> manualRecordService().startManualRecord(3L));
        verify(zlm, never()).startRecord(any(), anyString(), anyString(), anyInt());
    }

    /** 同一幂等请求不能换到另一档位，物理失败后恢复仍保持原子流意图。 */
    @Test
    void viewerIdentityAndRecoveryKeepResolvedProfile() {
        configuredChannel.setStreamIdentification("stream:0");
        props.getDualStreamVerifiedChannels().add("1:3");
        var sub = service.acquireViewer(3L, "码流页面", "原请求", 10L, "SUB");
        assertThrows(ServiceException.class,
                () -> service.acquireViewer(3L, "码流页面", "原请求", 10L, "MAIN"));
        var operation = store.get(sub.getSessionId());
        operation.setState(VideoOperation.State.FAILED);
        operation.setCleanupRequired(false);
        operation.getViewers().get(sub.getLeaseId()).setState("REVOKED");
        store.releaseStream(operation.getStream(), operation.getId());
        var recovered = service.recoverViewer(sub.getLeaseId(), "码流页面", "恢复请求", 10L);
        assertNotEquals(sub.getLeaseId(), recovered.getLeaseId());
        assertEquals("SUB", recovered.getSession().getStreamProfile());
        assertEquals("stream:1", store.get(recovered.getSessionId()).getStreamIdentification());
    }

    /** 共享物理子流后修改默认配置，明确子流租约仍按自身意图恢复。 */
    @Test
    void sharedViewerRecoveryKeepsIndividualProfile() {
        configuredChannel.setStreamIdentification("stream:1");
        props.getDualStreamVerifiedChannels().add("1:3");
        var first = service.acquireViewer(3L, "默认页面", "默认请求", 10L, "DEFAULT");
        var second = service.acquireViewer(3L, "子流页面", "子流请求", 11L, "SUB");
        assertEquals(first.getSessionId(), second.getSessionId());
        configuredChannel.setStreamIdentification("stream:0");
        var operation = store.get(first.getSessionId());
        operation.setState(VideoOperation.State.FAILED);
        operation.setCleanupRequired(false);
        operation.getViewers().values().forEach(lease -> lease.setState("REVOKED"));
        store.releaseStream(operation.getStream(), operation.getId());
        var recovered = service.recoverViewer(second.getLeaseId(), "子流页面", "恢复请求", 11L);
        assertEquals("SUB", recovered.getSession().getStreamProfile());
        assertEquals("stream:1", store.get(recovered.getSessionId()).getStreamIdentification());
        assertEquals("REVOKED", operation.getViewers().get(first.getLeaseId()).getState());
        var recoveredDefault = service.recoverViewer(first.getLeaseId(), "默认页面", "默认恢复", 10L);
        assertEquals("stream:0", store.get(recoveredDefault.getSessionId()).getStreamIdentification());
        assertNotEquals(recovered.getSessionId(), recoveredDefault.getSessionId());
        service.releaseViewer(second.getLeaseId(), 11L);
        assertEquals("ACTIVE", store.get(recovered.getSessionId()).getViewers().get(recovered.getLeaseId()).getState());
    }

    /** 幂等请求保留原始意图，不受后续默认配置变化影响。 */
    @Test
    void viewerRequestIdentityUsesRequestedProfile() {
        configuredChannel.setStreamIdentification("stream:1");
        props.getDualStreamVerifiedChannels().add("1:3");
        var first = service.acquireViewer(3L, "默认页面", "同一请求", 10L, "DEFAULT");
        assertThrows(ServiceException.class,
                () -> service.acquireViewer(3L, "默认页面", "同一请求", 10L, "SUB"));
        store.get(first.getSessionId()).getViewers().get(first.getLeaseId()).setStreamProfile(null);
        configuredChannel.setStreamIdentification("stream:0");
        var repeated = service.acquireViewer(3L, "默认页面", "同一请求", 10L, "DEFAULT");
        assertEquals(first.getLeaseId(), repeated.getLeaseId());
    }

    /**
     * 收上级音频与第三方收流不挂在设备上，清理时不能假定有设备。
     *
     * <p>真实登记按设备编号取绑定，编号为空直接炸：端口关不掉、流名不释放，
     * 巡检每轮重试每轮再炸，收流端口就永久漏在媒体节点上。
     */
    @Test
    void deviceLessSessionIsCleanedUpWithoutDevice() {
        VideoOperation op = new VideoOperation();
        op.setId("third-1");
        op.setTenantId(1L);
        op.setKind(VideoOperation.Kind.THIRD_PARTY);
        op.setState(VideoOperation.State.STARTING);
        op.setMediaServerId(4L);
        op.setStream("third-abcdef123456");
        op.setRtpRequested(true);
        op.setCleanupRequired(true);
        store.save(op);
        store.claimStream(op.getStream(), op.getId());

        service.stop("third-1");

        verify(zlm).close(node, "third-abcdef123456");
        assertNull(store.streamOwner("third-abcdef123456"));
        assertEquals(VideoOperation.State.STOPPED, store.get("third-1").getState());
    }

    @AfterEach
    void clear() {
        TenantContextHolder.clear();
    }

    @Test
    void disabledNeverCallsNetwork() {
        props.setEnabled(false);
        assertThrows(
                ServiceException.class,
                () -> service.preview(new VideoRuntimeReqVO().setChannelId(3L)));
        verifyNoInteractions(bus, zlm);
    }

    @Test
    void readyRequiresSipAndAuthenticatedMatchingHook() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        var order = inOrder(zlm, bus);
        order.verify(zlm).open(any(), anyString(), anyString(), eq("UDP"));
        order.verify(bus).post(anyString(), any());
        service.sipResult(
                new VideoGatewayEvent()
                        .setRegistrationId("registration")
                        .setGatewayId("gateway")
                        .setTenantId(1L)
                        .setDeviceId(2L)
                        .setRequestId(session.getId())
                        .setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        assertEquals("STARTING", service.session(session.getId()).getState());
        assertThrows(
                ServiceException.class,
                () -> service.mediaHook("wrong", 4L, "rtp", LIVE_STREAM, true));
        assertEquals("STARTING", service.session(session.getId()).getState());
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        assertEquals("READY", service.session(session.getId()).getState());
    }

    /** 同通道第二次预览复用同一路流：设备侧只收到一次 INVITE，媒体端口只申请一次。 */
    @Test
    void secondPreviewReusesSameStreamWithoutNewInvite() {
        var first = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(
                new VideoGatewayEvent()
                        .setRegistrationId("registration")
                        .setGatewayId("gateway")
                        .setTenantId(1L)
                        .setDeviceId(2L)
                        .setRequestId(first.getId())
                        .setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        when(zlm.sourceAbsent(any(), eq("rtp"), eq(LIVE_STREAM))).thenReturn(false);
        var second = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        assertEquals(first.getId(), second.getId(), "同通道预览复用同一会话");
        assertEquals("READY", second.getState());
        verify(zlm, times(1)).open(any(), anyString(), anyString(), anyString());
        verify(bus, times(1)).post(anyString(), any());
    }

    /** 缓存里有会话但媒体节点上流已消失时，必须重建而不是把不可播的会话当成可播。 */
    @Test
    void reuseRebuildsWhenStreamNoLongerExistsOnNode() {
        var first = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(
                new VideoGatewayEvent()
                        .setRegistrationId("registration")
                        .setGatewayId("gateway")
                        .setTenantId(1L)
                        .setDeviceId(2L)
                        .setRequestId(first.getId())
                        .setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        when(zlm.sourceAbsent(any(), eq("rtp"), eq(LIVE_STREAM))).thenReturn(true);
        var changing = assertThrows(ServiceException.class, () -> service.preview(new VideoRuntimeReqVO().setChannelId(3L)));
        assertEquals(1_050_100_043, changing.getCode());
        // 先等待旧代次的停止应答，再重建；旧清理不能关闭新流。
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setSessionId(first.getId()).setType(VideoGatewayEvent.Type.SESSION_ENDED));
        var second = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        assertNotEquals(first.getId(), second.getId(), "流不存在时重新建流");
        verify(zlm, times(2)).open(any(), anyString(), anyString(), anyString());
    }

    /** 无人观看：按需拉流开启时停止会话并允许媒体节点关流。 */
    @Test
    void noneReaderStopsSessionWhenStreamOnDemand() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        assertTrue(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        assertEquals("STOPPING", service.session(session.getId()).getState());
        verify(zlm).close(node, LIVE_STREAM);
    }

    /** 关闭按需拉流后，无人观看不停流，媒体节点也不得关流。 */
    @Test
    void noneReaderKeepsStreamWhenOnDemandDisabled() {
        props.setStreamOnDemand(false);
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        assertEquals("STARTING", service.session(session.getId()).getState());
        verify(zlm, never()).close(any(), anyString());
    }

    /** 计划录像必须同时保护媒体回调返回值，不能仍然授权媒体节点关流。 */
    @Test
    void noneReaderMustNotAuthorizeClosingPlanRecording() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        store.get(session.getId()).setPlanRecording(true);

        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        assertEquals("STARTING", service.session(session.getId()).getState());
        verify(zlm, never()).close(any(), anyString());
    }

    /** 停录失败必须保留系统持有者，下一轮重试成功后才允许回收。 */
    @Test
    void failedPlanStopKeepsRecordingAndRetriesWithoutStoppingViewer() {
        var viewer = service.acquireViewer(3L, "page", "request", 10L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        op.setPlanRecording(true);
        op.setRecording(true);
        var channel = new VideoChannelDO().setId(3L).setDeviceId(2L)
                .setSourceChannelId("34020000001320000001");
        doThrow(new IllegalStateException("媒体节点暂时不可用"))
                .doNothing().when(zlm).stopRecord(node, "rtp", LIVE_STREAM);

        service.stopPlanRecording(channel);
        assertTrue(op.isPlanRecording());
        assertTrue(op.isRecording());
        service.stopPlanRecording(channel);
        assertFalse(op.isPlanRecording());
        assertFalse(op.isRecording());
        assertEquals("ACTIVE", service.viewerSession(viewer.getLeaseId(), 10L).getState());
        verify(zlm, times(2)).stopRecord(node, "rtp", LIVE_STREAM);
        verify(zlm, never()).close(any(), anyString());
    }

    /** 仅由计划拉起的流在计划结束后也必须进入宽限回收。 */
    @Test
    void planOnlyStreamIsReclaimedAfterPlanEndsWithoutNewReaderHook() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        var op = store.get(session.getId());
        op.setState(VideoOperation.State.READY);
        op.setDeadline(Long.MAX_VALUE);
        op.setPlanRecording(true);
        op.setRecording(true);
        service.stopPlanRecording(new VideoChannelDO().setId(3L).setDeviceId(2L)
                .setSourceChannelId("34020000001320000001"));
        assertTrue(op.getViewerIdleUntil() > System.currentTimeMillis());
        op.setViewerIdleUntil(1);
        service.sweep();
        verify(zlm).close(node, LIVE_STREAM);
    }

    /** 原通道删除后仍按会话撤销旧计划，手动录像和其他租户不受影响。 */
    @Test
    void stalePlanReleaseUsesSessionAndKeepsManualRecording() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        var op = store.get(session.getId());
        op.setState(VideoOperation.State.READY);
        op.setPlanRecording(true);
        op.setManualRecording(true);
        op.setRecording(true);
        TenantContextHolder.setTenantId(2L);
        service.stopPlanRecording(new VideoChannelDO().setId(3L));
        assertTrue(op.isPlanRecording());
        TenantContextHolder.setTenantId(1L);
        service.stopPlanRecording(new VideoChannelDO().setId(3L));
        assertFalse(op.isPlanRecording());
        assertTrue(op.isManualRecording());
        assertTrue(op.isRecording());
        verify(zlm, never()).stopRecord(any(), anyString(), anyString());
    }

    /** 取流与登记计划持有权之间，无人观看回调不能插入并关闭来源流。 */
    @Test
    void planAdmissionAndNoneReaderShareStreamBoundary() throws Exception {
        var previewReturned = new java.util.concurrent.CountDownLatch(1);
        var continuePlan = new java.util.concurrent.CountDownLatch(1);
        var workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        var target = spy(service);
        doAnswer(invocation -> {
            var result = invocation.callRealMethod();
            previewReturned.countDown();
            assertTrue(continuePlan.await(5, java.util.concurrent.TimeUnit.SECONDS));
            return result;
        }).when(target).preview(any());
        try {
            var plan = workers.submit(() -> {
                TenantContextHolder.setTenantId(1L);
                try { target.startPlanRecording(new VideoChannelDO().setId(3L)); }
                finally { TenantContextHolder.clear(); }
            });
            assertTrue(previewReturned.await(5, java.util.concurrent.TimeUnit.SECONDS));
            var hook = workers.submit(() -> target.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
            assertThrows(java.util.concurrent.TimeoutException.class,
                    () -> hook.get(200, java.util.concurrent.TimeUnit.MILLISECONDS));
            continuePlan.countDown();
            plan.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertFalse(hook.get(5, java.util.concurrent.TimeUnit.SECONDS));
            verify(zlm, never()).close(any(), anyString());
        } finally {
            continuePlan.countDown();
            workers.shutdownNow();
        }
    }

    /** 级联正在引用的预览不能因为没有浏览器读者被回收。 */
    @Test
    void noneReaderMustKeepCascadeSource() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        var cascade = new VideoOperation();
        cascade.setId("cascade-viewer");
        cascade.setKind(VideoOperation.Kind.CASCADE_SEND);
        cascade.setState(VideoOperation.State.READY);
        cascade.setSourceSessionId(session.getId());
        cascade.setTenantId(1L);
        store.save(cascade);

        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        assertEquals("STARTING", service.session(session.getId()).getState());
    }

    @Test
    void viewerExitMustNotStopAnotherViewer() {
        var first = service.acquireViewer(3L, "page-a", "request-a", 10L);
        var second = service.acquireViewer(3L, "page-b", "request-b", 11L);
        assertEquals(first.getSession().getId(), second.getSession().getId());

        service.releaseViewer(first.getLeaseId(), 10L);
        assertEquals("ACTIVE", service.viewerSession(second.getLeaseId(), 11L).getState());
        assertNotEquals("STOPPED", store.get(second.getSession().getId()).getState().name());
        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        verify(zlm, times(1)).open(any(), anyString(), anyString(), anyString());
    }

    /** 手动录像也持有实时流，不能因最后观看者退出而中断。 */
    @Test
    void manualRecordingSurvivesLastViewerExit() {
        var viewer = service.acquireViewer(3L, "manual-page", "manual-request", 10L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        op.setDeadline(Long.MAX_VALUE);
        var manual = manualRecordService();
        manual.startManualRecord(3L);
        service.releaseViewer(viewer.getLeaseId(), 10L);
        op.setViewerIdleUntil(1);

        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        service.sweep();
        assertEquals(VideoOperation.State.READY, op.getState());
        verify(zlm, never()).close(any(), anyString());
        manual.stopManualRecord(3L);
        op.setViewerIdleUntil(1);
        assertTrue(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
    }

    @Test
    void repeatedManualRecordingRequestsAreIdempotent() {
        var viewer = service.acquireViewer(3L, "manual-page", "manual-request", 10L);
        store.get(viewer.getSessionId()).setState(VideoOperation.State.READY);
        var manual = manualRecordService();
        manual.startManualRecord(3L);
        manual.startManualRecord(3L);
        manual.stopManualRecord(3L);
        manual.stopManualRecord(3L);
        verify(zlm, times(1)).startRecord(node, "rtp", LIVE_STREAM, 0);
        verify(zlm, times(1)).stopRecord(node, "rtp", LIVE_STREAM);
    }

    @Test
    void manualRecordingStartFailureDoesNotInventRecordingHolder() {
        var viewer = service.acquireViewer(3L, "manual-page", "manual-request", 10L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        doThrow(new IllegalStateException("媒体拒绝录制")).when(zlm).startRecord(node, "rtp", LIVE_STREAM, 0);
        assertThrows(IllegalStateException.class, () -> manualRecordService().startManualRecord(3L));
        assertFalse(op.isManualRecording());
        assertFalse(op.isRecording());
    }

    @Test
    void manualStopFailureMustRemainVisibleAndKeepStreamProtected() {
        var viewer = service.acquireViewer(3L, "manual-page", "manual-request", 10L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        var manual = manualRecordService();
        manual.startManualRecord(3L);
        doThrow(new IllegalStateException("媒体连接失败")).when(zlm).stopRecord(node, "rtp", LIVE_STREAM);
        assertThrows(IllegalStateException.class, () -> manual.stopManualRecord(3L));
        service.releaseViewer(viewer.getLeaseId(), 10L);
        op.setViewerIdleUntil(1);
        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        assertTrue(op.isManualRecording());
        assertTrue(op.isRecording());
        doNothing().when(zlm).stopRecord(node, "rtp", LIVE_STREAM);
        manual.stopManualRecord(3L);
        manual.stopManualRecord(3L);
        assertFalse(op.isManualRecording());
        assertFalse(op.isRecording());
        verify(zlm, times(2)).stopRecord(node, "rtp", LIVE_STREAM);
        verify(zlm, never()).close(any(), anyString());
    }

    /** 无人观看的首分钟也要录像，不能等到下一次分钟调度才开录。 */
    @Test
    void coldPlanStartsOnceWhenMediaAndSipAreReady() {
        var channel = new VideoChannelDO().setId(3L);
        service.startPlanRecording(channel);
        var op = store.operations().stream().filter(VideoOperation::isPlanRecording).findFirst().orElseThrow();
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        verify(zlm, never()).startRecord(any(), anyString(), anyString(), anyInt());
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration").setGatewayId("gateway")
                .setTenantId(1L).setDeviceId(2L).setRequestId(op.getId()).setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        assertTrue(store.get(op.getId()).isRecording());
        service.stopPlanRecording(channel);
        verify(zlm).startRecord(node, "rtp", LIVE_STREAM, 0);
        verify(zlm).stopRecord(node, "rtp", LIVE_STREAM);
    }

    /** 告警冷启动从实际开录计时，续期与计划退出均不能打断同一录制。 */
    @Test
    void alarmSharesPlanAndExpiresIndependently() {
        var channel = new VideoChannelDO().setId(3L).setDeviceId(2L).setSourceChannelId("34020000001320000001");
        channel.setTenantId(1L);
        String id = service.openAlarmStream(channel, 10);
        assertEquals(0L, store.get(id).getAlarmRecordingUntil());
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration").setGatewayId("gateway")
                .setTenantId(1L).setDeviceId(2L).setRequestId(id).setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        long first = store.get(id).getAlarmRecordingUntil();
        assertTrue(first > 0);
        when(zlm.sourceAbsent(node, "rtp", LIVE_STREAM)).thenReturn(false);
        assertEquals(id, service.openAlarmStream(channel, 30));
        assertTrue(store.get(id).getAlarmRecordingUntil() > first);
        service.startPlanRecording(channel);
        service.stopPlanRecording(channel);
        verify(zlm).startRecord(node, "rtp", LIVE_STREAM, 0);
        verify(zlm, never()).stopRecord(node, "rtp", LIVE_STREAM);
        var op = store.get(id);
        op.setAlarmRecordingUntil(1);
        store.save(op);
        service.sweep();
        verify(zlm).stopRecord(node, "rtp", LIVE_STREAM);
        assertFalse(store.get(id).holdsAlarmRecording());
    }

    @Test
    void planAndManualRecordingReleaseIndependently() {
        var viewer = service.acquireViewer(3L, "manual-page", "manual-request", 10L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        op.setDeadline(Long.MAX_VALUE);
        var manual = manualRecordService();
        manual.startManualRecord(3L);
        when(zlm.sourceAbsent(node, "rtp", LIVE_STREAM)).thenReturn(false);
        var channel = new VideoChannelDO().setId(3L).setDeviceId(2L).setSourceChannelId("34020000001320000001");
        service.startPlanRecording(channel);
        manual.stopManualRecord(3L);
        verify(zlm, never()).stopRecord(any(), anyString(), anyString());
        manual.startManualRecord(3L);
        service.stopPlanRecording(channel);
        verify(zlm, never()).stopRecord(any(), anyString(), anyString());
        service.releaseViewer(viewer.getLeaseId(), 10L);
        op.setViewerIdleUntil(1);
        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        manual.stopManualRecord(3L);
        verify(zlm, times(1)).startRecord(node, "rtp", LIVE_STREAM, 0);
        verify(zlm, times(1)).stopRecord(node, "rtp", LIVE_STREAM);
    }

    private com.mlr.module.iot.service.video.record.VideoRecordServiceImpl manualRecordService() {
        var manual = new com.mlr.module.iot.service.video.record.VideoRecordServiceImpl();
        var nodes = mock(VideoMediaServerService.class);
        when(nodes.getMediaServer(4L)).thenReturn(node);
        org.springframework.test.util.ReflectionTestUtils.setField(manual, "store", store);
        org.springframework.test.util.ReflectionTestUtils.setField(manual, "runtime", service);
        org.springframework.test.util.ReflectionTestUtils.setField(manual, "mediaServers", nodes);
        org.springframework.test.util.ReflectionTestUtils.setField(manual, "media", zlm);
        org.springframework.test.util.ReflectionTestUtils.setField(manual, "properties", props);
        return manual;
    }

    @Test
    void recordingAndCascadeHoldersSurviveRepeatedViewerAndPlanExit() {
        var viewer = service.acquireViewer(3L, "mixed-page", "mixed-request", 10L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        op.setDeadline(Long.MAX_VALUE);
        var manual = manualRecordService();
        manual.startManualRecord(3L);
        when(zlm.sourceAbsent(node, "rtp", LIVE_STREAM)).thenReturn(false);
        var channel = new VideoChannelDO().setId(3L).setDeviceId(2L)
                .setSourceChannelId("34020000001320000001");
        service.startPlanRecording(channel);
        var cascade = new VideoOperation();
        cascade.setId("mixed-cascade"); cascade.setTenantId(1L);
        cascade.setKind(VideoOperation.Kind.CASCADE_SEND);
        cascade.setState(VideoOperation.State.READY);
        cascade.setSourceSessionId(op.getId()); cascade.setDeadline(Long.MAX_VALUE);
        store.save(cascade);

        service.releaseViewer(viewer.getLeaseId(), 10L);
        service.releaseViewer(viewer.getLeaseId(), 10L);
        service.stopPlanRecording(channel);
        service.stopPlanRecording(channel);
        verify(zlm, never()).stopRecord(any(), anyString(), anyString());
        manual.stopManualRecord(3L);
        manual.stopManualRecord(3L);
        verify(zlm, times(1)).stopRecord(node, "rtp", LIVE_STREAM);
        assertFalse(op.isRecording());
        op.setViewerIdleUntil(1);
        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        service.sweep();
        assertEquals(VideoOperation.State.READY, op.getState());
        verify(zlm, never()).close(any(), anyString());

        cascade.setState(VideoOperation.State.STOPPED);
        service.releaseSystemUse(op.getId());
        op.setViewerIdleUntil(1);
        assertTrue(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM);
        verify(zlm, times(1)).close(node, LIVE_STREAM);
    }

    @Test
    void viewerStatusOnlyPersistsActualLeaseChanges() {
        var viewer = service.acquireViewer(3L, "page", "request", 10L);
        var operation = store.get(viewer.getSessionId());
        var lease = operation.getViewers().get(viewer.getLeaseId());
        int savesBeforeStatus = store.saves;

        assertEquals("ACTIVE", service.viewerSession(viewer.getLeaseId(), 10L).getState());
        assertEquals(savesBeforeStatus, store.saves);

        lease.setExpiresAt(1L);
        assertThrows(ServiceException.class, () -> service.viewerSession(viewer.getLeaseId(), 10L));
        assertEquals("EXPIRED", lease.getState());
        assertTrue(operation.getViewerIdleUntil() > 0);
        assertEquals(savesBeforeStatus + 1, store.saves);
    }

    /** 健康会话和未到期租约不应每秒重新持久化。 */
    @Test
    void sweepDoesNotRewriteHealthyViewerBeforeExpiry() {
        var viewer = service.acquireViewer(3L, "page", "request", 10L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        op.setDeadline(Long.MAX_VALUE);
        int saved = store.saves;
        service.sweep();
        assertEquals(saved, store.saves);
        op.getViewers().get(viewer.getLeaseId()).setExpiresAt(1);
        service.sweep();
        assertEquals("EXPIRED", op.getViewers().get(viewer.getLeaseId()).getState());
        assertTrue(op.getViewerIdleUntil() > System.currentTimeMillis());
    }

    /** 物理取流失败可换新代次，明确退出或过期的观看意图不能自动复活。 */
    @Test
    void physicalFailureCanRecoverButExplicitExitCannotReacquire() {
        var viewer = service.acquireViewer(3L, "DEFAULT", 10L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.FAILED);
        op.setCleanupRequired(false);
        op.setRetainUntil(System.currentTimeMillis() + 60000);
        store.releaseStream(op.getStream(), op.getId());
        var failed = service.viewerSession(viewer.getLeaseId(), 10L);
        assertEquals("FAILED", failed.getSession().getState());
        assertTrue(failed.getSession().getPlayUrls().isEmpty());
        var recovered = service.recoverViewer(viewer.getLeaseId(), 10L);
        assertNotEquals(viewer.getSessionId(), recovered.getSessionId());
        assertEquals("ACTIVE", recovered.getState());
        assertEquals(recovered.getLeaseId(), service.recoverViewer(viewer.getLeaseId(), 10L).getLeaseId());
        assertEquals(1, store.get(recovered.getSessionId()).getViewers().size());
        service.releaseViewer(viewer.getLeaseId(), 10L);
        assertThrows(ServiceException.class,
                () -> service.recoverViewer(viewer.getLeaseId(), 10L));
    }

    @Test
    void physicalRecoveryRejectsOtherUserAndExpiredIntent() {
        var viewer = service.acquireViewer(3L, "page-a", "request-a", 10L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.FAILED);
        assertThrows(ServiceException.class,
                () -> service.recoverViewer(viewer.getLeaseId(), "page-a", "recovery-a", 11L));
        op.getViewers().get(viewer.getLeaseId()).setExpiresAt(0);
        assertThrows(ServiceException.class,
                () -> service.recoverViewer(viewer.getLeaseId(), "page-a", "recovery-a", 10L));
    }

    @Test
    void viewerOwnershipAndIdempotencyAreEnforced() {
        var first = service.acquireViewer(3L, "page-a", "request-a", 10L);
        var duplicate = service.acquireViewer(3L, "page-a", "request-a", 10L);
        assertEquals(first.getLeaseId(), duplicate.getLeaseId());
        assertThrows(ServiceException.class, () -> service.releaseViewer(first.getLeaseId(), 11L));
        assertThrows(ServiceException.class, () -> service.viewerSession(first.getLeaseId(), 11L));
        service.releaseViewer(first.getLeaseId(), 10L);
        assertEquals("RELEASED", service.releaseViewer(first.getLeaseId(), 10L).getState());
    }

    @Test
    void legacyStopMustNotBypassViewerProtection() {
        var viewer = service.acquireViewer(3L, "page-a", "request-a", 10L);
        assertThrows(ServiceException.class, () -> service.stop(viewer.getSession().getId()));
        assertEquals("ACTIVE", service.viewerSession(viewer.getLeaseId(), 10L).getState());
    }

    @Test
    void renewedViewerGetsNewExpiryAndExpiredViewerCannotReturn() {
        var viewer = service.acquireViewer(3L, "page-a", "request-a", 10L);
        var renewed = service.renewViewers(List.of(viewer.getLeaseId()), 10L).get(0);
        assertEquals("ACTIVE", renewed.getState());
        assertTrue(renewed.getExpiresAt() >= viewer.getExpiresAt());
        store.get(viewer.getSession().getId()).getViewers().get(viewer.getLeaseId()).setExpiresAt(0);
        assertThrows(ServiceException.class, () -> service.viewerSession(viewer.getLeaseId(), 10L));
    }

    @Test
    void releasedRequestDoesNotReviveAndBatchRenewalIsIndependent() {
        var first = service.acquireViewer(3L, "page-a", "request-a", 10L);
        var second = service.acquireViewer(3L, "page-b", "request-b", 11L);
        service.releaseViewer(first.getLeaseId(), 10L);
        var duplicate = service.acquireViewer(3L, "page-a", "request-a", 10L);
        assertEquals(first.getLeaseId(), duplicate.getLeaseId());
        assertEquals("RELEASED", duplicate.getState());
        assertNull(duplicate.getSession());
        var renewed = service.renewViewers(List.of(first.getLeaseId(), second.getLeaseId()), 11L);
        assertEquals("REVOKED", renewed.get(0).getState());
        assertNull(renewed.get(0).getSessionId());
        assertEquals("ACTIVE", renewed.get(1).getState());
    }

    @Test
    void lastViewerExitHasGraceAndSweepKeepsPlanOrCascade() {
        var viewer = service.acquireViewer(3L, "page-a", "request-a", 10L);
        service.releaseViewer(viewer.getLeaseId(), 10L);
        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM));
        var op = store.get(viewer.getSessionId());
        op.setViewerIdleUntil(1);
        op.setPlanRecording(true);
        service.sweep();
        assertNotEquals(VideoOperation.State.STOPPED, op.getState());
        op.setPlanRecording(false);
        op.setViewerIdleUntil(1);
        var cascade = new VideoOperation();
        cascade.setId("cascade-viewer");
        cascade.setKind(VideoOperation.Kind.CASCADE_SEND);
        cascade.setState(VideoOperation.State.READY);
        cascade.setSourceSessionId(op.getId());
        cascade.setTenantId(1L);
        cascade.setDeadline(Long.MAX_VALUE);
        store.save(cascade);
        service.sweep();
        assertNotEquals(VideoOperation.State.STOPPED, op.getState());
        cascade.setState(VideoOperation.State.STOPPED);
        op.setViewerIdleUntil(1);
        service.sweep();
        verify(zlm).close(any(), eq(LIVE_STREAM));
    }

    @Test
    void viewerPlayIsDeniedAfterCurrentPermissionIsRevoked() {
        String token = readyViewerToken();
        when(permissions.hasAnyPermissions(eq(10L), any()))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(false));
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    @Test
    void viewerPlayIsDeniedWhenCurrentChannelBelongsToAnotherTenant() {
        String token = readyViewerToken();
        configuredChannel.setTenantId(2L);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    @Test
    void authorizedViewerUsesLeaseUserAndSignedTenantWithoutLogin() {
        String token = readyViewerToken();
        TenantContextHolder.setTenantId(9L);
        TenantContextHolder.setIgnore(true);
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        doAnswer(call -> {
            assertEquals(1L, TenantContextHolder.getTenantId());
            assertFalse(TenantContextHolder.isIgnore());
            return com.mlr.framework.common.pojo.CommonResult.success(true);
        }).when(permissions).hasAnyPermissions(eq(10L), any());
        assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        verify(permissions).hasAnyPermissions(eq(10L), eq("iot:video-channel:preview"));
        assertEquals(9L, TenantContextHolder.getTenantId());
        assertTrue(TenantContextHolder.isIgnore());
    }

    @Test
    void warehouseFenceViewerPlaysWhileItsChannelBelongsToTheAuthorizedDepartment() {
        configuredChannel.setDeptId(101L);
        var viewer = service.acquireWarehouseFenceViewer(3L, "围栏分析", "取流请求", 101L);
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setRequestId(viewer.getSessionId()).setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        String url = service.viewerSession(viewer.getLeaseId(), -3L).getSession().getPlayUrls().get("fmp4");
        String token = url.substring(url.indexOf("?token=") + 7);

        assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        configuredChannel.setDeptId(102L);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        configuredChannel.setDeptId(101L);
        service.releaseViewer(viewer.getLeaseId(), -3L);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    @Test
    void viewerReleasedDuringPermissionRpcCannotFinishAuthorization() throws Exception {
        String token = readyViewerToken();
        String leaseId = cn.hutool.jwt.JWTUtil.parseToken(token).getPayload("viewer").toString();
        var entered = new java.util.concurrent.CountDownLatch(1);
        var proceed = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            assertTrue(proceed.await(5, java.util.concurrent.TimeUnit.SECONDS));
            return com.mlr.framework.common.pojo.CommonResult.success(true);
        }).when(permissions).hasAnyPermissions(eq(10L), any());
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var authorization = executor.submit(() -> {
                try { service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token); }
                finally { TenantContextHolder.clear(); }
            });
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("RELEASED", service.releaseViewer(leaseId, 10L).getState());
            proceed.countDown();
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> authorization.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertInstanceOf(ServiceException.class, failure.getCause());
        } finally {
            proceed.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test
    void viewerExpiredDuringPermissionRpcCannotFinishAuthorization() {
        String token = readyViewerToken();
        var jwt = cn.hutool.jwt.JWTUtil.parseToken(token);
        var lease = store.get(jwt.getPayload("sub").toString()).getViewers()
                .get(jwt.getPayload("viewer").toString());
        doAnswer(call -> {
            lease.setExpiresAt(System.currentTimeMillis() - 1);
            return com.mlr.framework.common.pojo.CommonResult.success(true);
        }).when(permissions).hasAnyPermissions(eq(10L), any());
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"null", "error", "unavailable"})
    void viewerPlayFailsClosedWhenPermissionResultIsUnavailable(String failure) {
        String token = readyViewerToken();
        switch (failure) {
            case "null" -> when(permissions.hasAnyPermissions(eq(10L), any())).thenReturn(null);
            case "error" -> when(permissions.hasAnyPermissions(eq(10L), any()))
                    .thenReturn(com.mlr.framework.common.pojo.CommonResult.error(500, "权限服务异常"));
            case "unavailable" -> when(permissions.hasAnyPermissions(eq(10L), any()))
                    .thenThrow(new IllegalStateException("权限服务不可达"));
            default -> fail("未知用例");
        }
        TenantContextHolder.setTenantId(9L);
        TenantContextHolder.setIgnore(true);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        assertEquals(9L, TenantContextHolder.getTenantId());
        assertTrue(TenantContextHolder.isIgnore());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"missing", "deleted", "device", "disabledTenant"})
    void viewerPlayRejectsCurrentResourceChanges(String change) {
        String token = readyViewerToken();
        switch (change) {
            case "missing" -> when(channelMapper.selectById(3L)).thenReturn(null);
            case "deleted" -> configuredChannel.setDeleted(true);
            case "device" -> configuredChannel.setDeviceId(8L);
            case "disabledTenant" -> props.getDisabledTenants().add(1L);
            default -> fail("未知用例");
        }
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    private String readyViewerToken() {
        var viewer = service.acquireViewer(3L, "page-current", "request-current", 10L);
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setRequestId(viewer.getSessionId()).setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        String url = service.viewerSession(viewer.getLeaseId(), 10L).getSession().getPlayUrls().get("flv");
        return url.substring(url.indexOf("?token=") + 7);
    }

    @Test void supervisionViewerUsesBoundShortLeaseWithoutGrantingNativeDevicePermissions() {
        String authority=UUID.randomUUID()+":1:CAMERA:3:272";
        var viewer=service.supervisionViewer("acquire",3L,272L,null,"监管页面","原请求",authority);
        assertTrue(viewer.getExpiresAt()<=System.currentTimeMillis()+30000);
        assertThrows(ServiceException.class,()->service.renewViewers(List.of(viewer.getLeaseId()),272L).stream().filter(v->v.getState().equals("ACTIVE")).findFirst().orElseThrow(()->new ServiceException(403,"无权限")));
        assertThrows(ServiceException.class,()->service.viewerSession(viewer.getLeaseId(),272L));
        assertThrows(ServiceException.class,()->service.supervisionViewer("session",3L,272L,viewer.getLeaseId(),null,null,authority.replace(":1:CAMERA",":2:CAMERA")));
        service.mediaHook(props.getHookSecret(),4L,"rtp",LIVE_STREAM,true);
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration").setGatewayId("gateway").setTenantId(1L).setDeviceId(2L).setRequestId(viewer.getSessionId()).setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        var session=service.supervisionViewer("session",3L,272L,viewer.getLeaseId(),null,null,authority);
        String url=session.getSession().getPlayUrls().get("flv"),token=url.substring(url.indexOf("?token=")+7);
        when(permissions.hasAnyPermissions(eq(272L),any())).thenReturn(com.mlr.framework.common.pojo.CommonResult.success(false));
        assertDoesNotThrow(()->service.authorizePlay(props.getHookSecret(),4L,"rtp",LIVE_STREAM,token));
        assertEquals("ACTIVE",service.supervisionViewer("renew",3L,272L,viewer.getLeaseId(),null,null,authority).getState());
        service.supervisionViewer("release",3L,272L,viewer.getLeaseId(),null,null,authority);
        assertThrows(ServiceException.class,()->service.authorizePlay(props.getHookSecret(),4L,"rtp",LIVE_STREAM,token));
        verify(permissions,never()).hasAnyPermissions(eq(272L),any());
    }

    @Test
    void viewerTokenIsRevokedWhenItsLeaseExitsButOtherViewerStillPlays() {
        var first = service.acquireViewer(3L, "page-a", "request-a", 10L);
        var second = service.acquireViewer(3L, "page-b", "request-b", 11L);
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setRequestId(first.getSessionId()).setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        String firstUrl = service.viewerSession(first.getLeaseId(), 10L).getSession().getPlayUrls().get("flv");
        String secondUrl = service.viewerSession(second.getLeaseId(), 11L).getSession().getPlayUrls().get("flv");
        String firstToken = firstUrl.substring(firstUrl.indexOf("?token=") + 7);
        String secondToken = secondUrl.substring(secondUrl.indexOf("?token=") + 7);
        service.releaseViewer(first.getLeaseId(), 10L);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, firstToken));
        assertDoesNotThrow(
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, secondToken));
    }

    @Test
    void transientMediaQueryDoesNotTerminateSharedReadyStream() throws Exception {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setRequestId(session.getId()).setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        try (var mediaServer = new okhttp3.mockwebserver.MockWebServer()) {
            mediaServer.start();
            mediaServer.enqueue(new okhttp3.mockwebserver.MockResponse().setResponseCode(503));
            mediaServer.enqueue(new okhttp3.mockwebserver.MockResponse()
                    .setHeader("Content-Type", "application/json").setBody("{\"code\":0,\"data\":null}"));
            node.setApiPort(mediaServer.getPort()).setSecret("test-secret");
            org.springframework.test.util.ReflectionTestUtils.setField(service, "media", new VideoZlmClient(props));

            for (int attempt = 0; attempt < 2; attempt++) {
                assertThrows(ServiceException.class, () -> service.acquireViewer(3L, "page-a", "request-a", 10L));
                assertEquals(VideoOperation.State.READY, store.get(session.getId()).getState());
                assertEquals(session.getId(), store.streamOwner(LIVE_STREAM));
            }

            assertEquals(2, mediaServer.getRequestCount());
            assertEquals("/index/api/getMediaList", mediaServer.takeRequest().getPath());
            assertEquals("/index/api/getMediaList", mediaServer.takeRequest().getPath());
            verify(bus, times(1)).post(anyString(), any());
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void reuseDoesNotOverrideStopWhileQueryingMedia(boolean sourceAbsent) {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setSessionId(session.getId()).setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        doThrow(new IllegalStateException("节点关闭收流暂未确认")).when(zlm).close(node, LIVE_STREAM);
        when(zlm.sourceAbsent(node, "rtp", LIVE_STREAM)).thenAnswer(call -> {
            service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                    .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                    .setSessionId(session.getId()).setType(VideoGatewayEvent.Type.SESSION_ENDED));
            return sourceAbsent;
        });

        var changing = assertThrows(ServiceException.class, () -> service.preview(new VideoRuntimeReqVO().setChannelId(3L)));
        assertEquals(1_050_100_043, changing.getCode());
        var operation = store.get(session.getId());
        assertEquals(VideoOperation.State.STOPPING, operation.getState());
        assertTrue(operation.isCleanupRequired());
        assertEquals(session.getId(), store.streamOwner(LIVE_STREAM));
        verify(zlm).close(node, LIVE_STREAM);
    }

    /** SIP 非成功响应、网关等待超时及其他故障分别呈现，设备原始原因不返回页面。 */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "486,设备私有字段,设备返回 SIP 486，信令请求未成功",
        "408,设备私有字段,设备返回 SIP 408，信令请求未成功",
        ",设备信令响应超时,等待设备信令响应超时",
        ",设备私有字段,设备信令处理失败"
    })
    void viewerReceivesSanitizedSipFailure(Integer status, String reason, String expected) {
        var viewer = service.acquireViewer(3L, "DEFAULT", 10L);
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration").setGatewayId("gateway")
                .setTenantId(1L).setDeviceId(2L).setSessionId(viewer.getSessionId())
                .setType(VideoGatewayEvent.Type.SIP_FAILED).setStatusCode(status).setReason(reason));
        assertEquals(expected, service.viewerSession(viewer.getLeaseId(), 10L).getSession().getMessage());
    }

    /** 同一会话的后续失败回报由定时清理处理，避免立即发出下一条挂断命令。 */
    @Test
    void cleanupFailureDoesNotPublishAnotherBye() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        var failure = new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setSessionId(session.getId()).setType(VideoGatewayEvent.Type.SIP_FAILED);
        service.sipResult(failure);
        assertEquals(VideoOperation.State.FAILED, store.get(session.getId()).getState());
        assertTrue(store.get(session.getId()).isCleanupRequired());
        service.sipResult(failure);
        verify(bus, times(2)).post(anyString(), any());
    }

    @Test
    void unregisterRequiresConfirmedAbsenceWhenStreamNameIsReused() {
        var request = new VideoRuntimeReqVO().setChannelId(3L);
        var old = service.preview(request);
        service.stop(old.getId());
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setSessionId(old.getId()).setType(VideoGatewayEvent.Type.SESSION_ENDED));
        var current = service.preview(request);
        assertNotEquals(old.getId(), current.getId());
        clearInvocations(zlm, bus);
        when(zlm.sourceAbsent(node, "rtp", LIVE_STREAM, "rtsp")).thenReturn(true);
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, false);
        assertEquals(VideoOperation.State.STARTING, store.get(current.getId()).getState());
        assertEquals(current.getId(), store.streamOwner(LIVE_STREAM));
        verify(zlm, never()).close(node, LIVE_STREAM);
        verifyNoInteractions(bus);

        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setSessionId(current.getId()).setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        clearInvocations(zlm, bus);
        when(zlm.sourceAbsent(node, "rtp", LIVE_STREAM, "rtsp"))
                .thenReturn(false)
                .thenThrow(new IllegalStateException("节点查询失败"))
                .thenReturn(true);

        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, false);
        assertEquals(VideoOperation.State.READY, store.get(current.getId()).getState());
        assertThrows(RuntimeException.class,
                () -> service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, false));
        assertEquals(VideoOperation.State.READY, store.get(current.getId()).getState());
        assertEquals(current.getId(), store.streamOwner(LIVE_STREAM));
        verify(zlm, never()).close(node, LIVE_STREAM);
        verifyNoInteractions(bus);

        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, false);
        assertEquals(VideoOperation.State.FAILED, store.get(current.getId()).getState());
        verify(zlm).close(node, LIVE_STREAM);
    }

    @Test
    void unregisterReturnsRetryableStatusWhenMediaProbeFails() throws Exception {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setSessionId(session.getId()).setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        node.setNodeCode("node-1");
        when(zlm.sourceAbsent(node, "rtp", LIVE_STREAM, "rtsp"))
                .thenThrow(new IllegalStateException("节点查询失败"));
        var hookApi = new com.mlr.module.iot.api.video.VideoMediaHookApi(service,
                mock(com.mlr.module.iot.service.video.source.VideoStreamSourceService.class),
                mock(com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService.class));
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(hookApi).build();
        var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/rpc-api/iot/video/hook/4/on_stream_changed")
                        .param("hookKey", props.getHookSecret())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("""
                                {"mediaServerId":"node-1","schema":"rtsp","app":"rtp","stream":"%s","regist":false}
                                """.formatted(LIVE_STREAM)))
                .andReturn().getResponse();
        assertEquals(503, response.getStatus());
        assertEquals(VideoOperation.State.READY, store.get(session.getId()).getState());
        verify(zlm, never()).close(node, LIVE_STREAM);
    }

    @Test
    void stoppingGenerationMustKeepStreamUntilCleanupCompletes() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.stop(session.getId());
        assertTrue(store.get(session.getId()).isCleanupRequired());
        var changing = assertThrows(ServiceException.class, () -> service.acquireViewer(3L, "DEFAULT", 10L));
        assertEquals(1_050_100_043, changing.getCode());
        assertEquals(session.getId(), store.streamOwner(LIVE_STREAM));
        verify(zlm, times(1)).open(any(), anyString(), anyString(), anyString());
    }

    /** 真正达到用户租约额度时仍返回限额错误，保留已有观看权。 */
    @Test
    void viewerQuotaIsDistinctFromStreamTransition() {
        props.setMaxViewerLeasesPerUser(1);
        var viewer = service.acquireViewer(3L, "DEFAULT", 10L);
        var quota = assertThrows(ServiceException.class, () -> service.acquireViewer(3L, "DEFAULT", 10L));
        assertEquals(1_050_100_025, quota.getCode());
        assertEquals("ACTIVE", service.viewerSession(viewer.getLeaseId(), 10L).getState());
    }

    @Test
    void legacyBrowserQueryCannotBypassReleasedViewerLease() {
        var first = service.acquireViewer(3L, "page-a", "request-a", 10L);
        service.acquireViewer(3L, "page-b", "request-b", 11L);
        service.releaseViewer(first.getLeaseId(), 10L);
        assertThrows(ServiceException.class, () -> service.browserSession(first.getSessionId(), 10L));
        assertEquals("ACTIVE", service.browserSession(first.getSessionId(), 11L).getState());
    }

    /**
     * 录像下载没有观看者，不能按无人观看回收。
     *
     * <p>下载是后台向设备取流写文件，全程不会有人"在看"。按无人观看关掉，就是把正在下载的录像掐断。
     */
    @Test
    void noneReaderKeepsDownloadRunning() {
        var session =
                service.download(
                        new VideoRuntimeReqVO()
                                .setChannelId(3L)
                                .setStartTime(java.time.LocalDateTime.now().minusHours(1))
                                .setEndTime(java.time.LocalDateTime.now()));
        String stream = store.get(session.getId()).getStream();
        service.mediaHook(props.getHookSecret(), 4L, "rtp", stream, true);

        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", stream));

        verify(zlm, never()).close(any(), anyString());
        assertNotEquals("STOPPING", service.session(session.getId()).getState());
    }

    /**
     * 语音广播被媒体节点停发时要告诉设备一声，并把登记收敛。
     *
     * <p>发流停掉这件事没有任何信令会回到平台，只有媒体节点的停发回调。不处理的话登记会一直停在
     * 「正在发送」，页面显示在广播，设备那头却早就没有声音了。
     */
    @Test
    void mediaSendStoppedEndsBroadcastAndNotifiesDevice() {
        VideoOperation op = new VideoOperation();
        op.setId("broadcast-1");
        op.setTenantId(1L);
        op.setDeviceId(2L);
        op.setGatewayId("gateway");
        op.setRegistrationId("registration");
        op.setKind(VideoOperation.Kind.BROADCAST);
        op.setState(VideoOperation.State.READY);
        op.setMediaServerId(4L);
        op.setSourceApp("rtp");
        op.setStream("audio-stream");
        op.setInviteId("invite-1");
        op.setRemoteSsrc("0102030405");
        store.save(op);

        assertEquals(
                1, service.sendRtpStoppedHook(props.getHookSecret(), 4L, "rtp", "audio-stream"));

        var stopped = store.get("broadcast-1");
        assertEquals(VideoOperation.State.STOPPED, stopped.getState());
        assertNull(stopped.getRemoteSsrc(), "媒体节点已停发，SSRC 要清掉，后续清理不必再停一次");
        var captor = org.mockito.ArgumentCaptor.forClass(VideoSipCommand.class);
        verify(bus).post(anyString(), captor.capture());
        assertEquals(VideoSipCommand.Type.BROADCAST_STOP, captor.getValue().getType());
        assertEquals("invite-1", captor.getValue().getInviteId());
        verify(zlm, never()).stopSendRtp(any(), anyString(), anyString(), anyString());
    }

    /** 停的是别的流时，本路广播不受影响。 */
    @Test
    void mediaSendStoppedIgnoresOtherStreams() {
        VideoOperation op = new VideoOperation();
        op.setId("broadcast-1");
        op.setTenantId(1L);
        op.setKind(VideoOperation.Kind.BROADCAST);
        op.setState(VideoOperation.State.READY);
        op.setMediaServerId(4L);
        op.setSourceApp("rtp");
        op.setStream("audio-stream");
        store.save(op);

        assertEquals(
                0, service.sendRtpStoppedHook(props.getHookSecret(), 4L, "rtp", "another-stream"));

        assertEquals(VideoOperation.State.READY, store.get("broadcast-1").getState());
    }

    /** 设备用自己的 SSRC 应答时，必须校正媒体端过滤，否则收不到流。 */
    @Test
    void deviceProvidedSsrcUpdatesMediaFilter() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.sipResult(
                new VideoGatewayEvent()
                        .setRegistrationId("registration")
                        .setGatewayId("gateway")
                        .setTenantId(1L)
                        .setDeviceId(2L)
                        .setRequestId(session.getId())
                        .setSsrc("0200000009")
                        .setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        // 设备未开启 SSRC 校验时放开过滤，避免按平台下发值把设备的包全部丢弃。
        verify(zlm).updateSsrc(node, LIVE_STREAM, "0");
        assertEquals("STARTING", service.session(session.getId()).getState());
    }

    /** 播放地址覆盖页面与移动端实际需要的协议，未配置端口的协议不生成地址。 */
    @Test
    void readySessionExposesAllConfiguredProtocols() {
        node.setWsFlvPort(8080).setRtspPort(554).setRtmpPort(1935).setRtcPort(8080);
        var viewer = service.acquireViewer(3L, "凭据页面", "凭据请求", 10L);
        var session = viewer.getSession();
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(
                new VideoGatewayEvent()
                        .setRegistrationId("registration")
                        .setGatewayId("gateway")
                        .setTenantId(1L)
                        .setDeviceId(2L)
                        .setRequestId(session.getId())
                        .setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        var urls = service.viewerSession(viewer.getLeaseId(), 10L).getSession().getPlayUrls();
        assertTrue(urls.get("flv").contains("/rtp/" + LIVE_STREAM + ".live.flv"));
        assertTrue(urls.get("ws_flv").startsWith("ws://"));
        assertTrue(urls.get("rtsp").startsWith("rtsp://"));
        assertTrue(urls.get("rtmp").startsWith("rtmp://"));
        assertTrue(urls.get("rtc").contains("/index/api/webrtc"));
        // 自带查询串的地址（WebRTC）追加令牌必须用 &，否则 type=play?token= 让节点解析不出参数
        urls.values().forEach(url -> assertEquals(1, url.chars().filter(c -> c == '?').count(), url));
        assertTrue(urls.get("rtc").contains("type=play&token="));
        assertFalse(urls.containsKey("https_flv"), "未配置 HTTPS 端口就不给出加密地址");
    }

    @Test
    void absentWebRtcPortsDoNotAdvertiseHttpPortsAsSignalingEndpoints() {
        node.setHttpPort(19445).setHttpsPort(19443).setRtcPort(null).setRtcsPort(null);
        var urls = service.playUrls(node, "rtp", LIVE_STREAM);
        assertTrue(urls.containsKey("flv"));
        assertTrue(urls.containsKey("https_hls"));
        assertFalse(urls.containsKey("rtc"));
        assertFalse(urls.containsKey("rtcs"));
        node.setRtcsPort(19443);
        assertTrue(service.playUrls(node, "rtp", LIVE_STREAM).get("rtcs").startsWith("https://"));
    }

    @Test
    void foreignTenantCannotReadOrStopSession() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        TenantContextHolder.setTenantId(9L);
        assertThrows(ServiceException.class, () -> service.session(session.getId()));
        assertThrows(ServiceException.class, () -> service.stop(session.getId()));
    }

    @Test
    void timeoutReleasesRtpAndDoesNotReturnPlaybackUrl() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        store.get(session.getId()).setDeadline(0);
        service.sweep();
        assertEquals("FAILED", service.session(session.getId()).getState());
        assertTrue(service.session(session.getId()).getPlayUrls().isEmpty());
        verify(zlm).close(node, LIVE_STREAM);
    }

    @Test
    void ssrcSelectionAndSaveUseOneSharedLock() {
        var scannedUnderLock = new java.util.concurrent.atomic.AtomicBoolean();
        var savedUnderLock = new java.util.concurrent.atomic.AtomicBoolean();
        store.beforeReadOperations = () -> {
            var lock = store.locks.get("ssrc-allocation");
            if (lock != null && lock.isHeldByCurrentThread()) scannedUnderLock.set(true);
        };
        store.beforeSave = op -> {
            if (op.getSsrc() != null && !op.isRtpRequested()) {
                var lock = store.locks.get("ssrc-allocation");
                savedUnderLock.set(scannedUnderLock.get() && lock != null && lock.isHeldByCurrentThread());
            }
        };

        assertEquals("STARTING", service.preview(new VideoRuntimeReqVO().setChannelId(3L)).getState());

        assertTrue(savedUnderLock.get());
    }

    @Test
    void cleanupPersistsFinalStateBeforeReleasingStreamOwnership() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        int savesBeforeStop = store.saves;
        store.beforeStreamRelease = () -> {
            assertTrue(store.saves > savesBeforeStop);
            var cleaned = store.get(session.getId());
            assertEquals(VideoOperation.State.STOPPED, cleaned.getState());
            assertTrue(cleaned.isRtpClosed());
            assertFalse(cleaned.isCleanupRequired());
        };

        service.sipResult(new VideoGatewayEvent().setRegistrationId("registration")
                .setGatewayId("gateway").setTenantId(1L).setDeviceId(2L)
                .setSessionId(session.getId()).setType(VideoGatewayEvent.Type.SESSION_ENDED));

        assertNull(store.streamOwner(LIVE_STREAM));
    }

    @Test
    void lateSuccessCannotResurrectStoppedSession() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.stop(session.getId());
        // 停止中仍保留流名占用；迟到的到流回调不能把旧代次拉回就绪。
        assertThrows(
                ServiceException.class,
                () -> service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true));
        assertEquals("STOPPING", service.session(session.getId()).getState());
    }

    @Test
    void byeUsesIndependentRequestAndNeedsAcknowledgement() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        assertEquals("STOPPING", service.stop(session.getId()).getState());
        var captor = org.mockito.ArgumentCaptor.forClass(VideoSipCommand.class);
        verify(bus, times(2)).post(anyString(), captor.capture());
        var bye = captor.getAllValues().get(1);
        assertNotEquals(session.getId(), bye.getRequestId());
        assertEquals(session.getId(), bye.getSessionId());
        service.sipResult(
                new VideoGatewayEvent()
                        .setRegistrationId("registration")
                        .setGatewayId("gateway")
                        .setTenantId(1L)
                        .setDeviceId(2L)
                        .setRequestId(bye.getRequestId())
                        .setSessionId(session.getId())
                        .setType(VideoGatewayEvent.Type.SESSION_ENDED));
        assertEquals("STOPPED", service.session(session.getId()).getState());
    }

    /**
     * 设备中途重新注册（注册编号变了）后，结束回报仍要能收尾。
     *
     * <p>dev 实机复现：拒收后平台等不到挂断确认，反复补发挂断，两分钟积压近千条命令。
     * 放行只限结束、失败两类，它们只会让本会话收尾；接受类回报仍须注册编号一致。
     */
    @Test
    void sessionEndedFromNewerRegistrationStillStopsSession() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.stop(session.getId());
        service.sipResult(
                new VideoGatewayEvent()
                        .setRegistrationId("registration-2")
                        .setGatewayId("gateway")
                        .setTenantId(1L)
                        .setDeviceId(2L)
                        .setSessionId(session.getId())
                        .setType(VideoGatewayEvent.Type.SESSION_ENDED));
        assertEquals("STOPPED", service.session(session.getId()).getState());
    }

    @Test
    void lateDeviceStopConfirmationClearsPersistentDownloadUncertainty() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        var op = store.get(session.getId());
        op.setRecordTaskId(100L);
        op.setState(VideoOperation.State.STOPPED);
        op.setCleanupRequired(false);
        op.setByeConfirmed(true);
        op.setDownloadDeviceStopUnconfirmed(true);
        service.sipResult(new VideoGatewayEvent().setGatewayId("gateway").setTenantId(1L)
                .setDeviceId(2L).setRegistrationId("registration-2")
                .setSessionId(session.getId()).setType(VideoGatewayEvent.Type.SESSION_ENDED));
        assertFalse(store.get(session.getId()).isDownloadDeviceStopUnconfirmed());
        assertEquals("STOPPED", store.get(session.getId()).getState().name());
    }

    /** 国标推流只认本节点上仍在进行的会话自己申请的那一路流。 */
    @Test
    void gbPublishIsAcceptedOnlyForLiveSessionOnSameNode() {
        service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        assertEquals(VideoOperation.Kind.PREVIEW, service.gbPublishKind(4L, LIVE_STREAM));
        assertNull(service.gbPublishKind(9L, LIVE_STREAM), "别的节点收到同名流不能放行");
        assertNull(service.gbPublishKind(4L, "34020000001320000099_34020000001320000099"));
    }

    @Test
    void acceptedFromOtherRegistrationIsStillRejected() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        assertThrows(
                ServiceException.class,
                () ->
                        service.sipResult(
                                new VideoGatewayEvent()
                                        .setRegistrationId("registration-2")
                                        .setGatewayId("gateway")
                                        .setTenantId(1L)
                                        .setDeviceId(2L)
                                        .setRequestId(session.getId())
                                        .setType(VideoGatewayEvent.Type.SIP_ACCEPTED)));
        assertEquals("STARTING", service.session(session.getId()).getState());
    }

    @Test
    void playbackRejectsMoreThanExactlySevenDays() {
        var from = java.time.LocalDateTime.of(2026, 9, 1, 0, 0);
        assertThrows(
                ServiceException.class,
                () ->
                        service.playback(
                                new VideoRuntimeReqVO()
                                        .setChannelId(3L)
                                        .setStartTime(from)
                                        .setEndTime(from.plusDays(7).plusSeconds(1))));
        verifyNoInteractions(zlm, bus);
    }

    /** 失败或收流结束不能冒充最终文件已经完成。 */
    @Test
    void failedOrStoppedDownloadCannotReportFileCompletion() {
        var op = readyCredentialOperation(VideoOperation.Kind.DOWNLOAD);
        op.setReadyAt(System.currentTimeMillis() - 1000);
        for (var state : java.util.List.of(VideoOperation.State.FAILED, VideoOperation.State.STOPPED)) {
            op.setState(state);
            assertNull(service.session(op.getId()).getProgress(), "收流终态不能证明文件完成：" + state);
        }
    }

    @Test
    void elapsedDownloadEstimateCannotReportFileCompletion() {
        var op = readyCredentialOperation(VideoOperation.Kind.DOWNLOAD);
        op.setStartTime(java.time.LocalDateTime.now().minusMinutes(1));
        op.setEndTime(op.getStartTime().plusMinutes(1));
        op.setReadyAt(System.currentTimeMillis() - 120_000);
        op.setDownloadSpeed(2);
        var progress = service.session(op.getId()).getProgress();
        assertNotNull(progress);
        assertTrue(progress < 100, "时钟估算不能证明非空文件已完成且可授权交付");
    }

    /** 缺少用户及明确用途的旧通用凭据不能继续匿名播放。 */
    @Test
    void legacyTokenWithoutUserAndPurposeIsRejected() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        String token = cn.hutool.jwt.JWTUtil.createToken(
                Map.of("sub", op.getId(), "aud", "iot-video-play", "tenant", 1L,
                        "exp", java.time.Instant.now().getEpochSecond() + 60),
                props.getHookSecret().getBytes(StandardCharsets.UTF_8));
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    /** 匿名回调必须复查浏览器凭据中可信用户当前的回放权限。 */
    @Test
    void browserPlaybackTokenIsRejectedAfterPermissionRevocation() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        String token = purposeToken(op, "browser", 10L);
        when(permissions.hasAnyPermissions(eq(10L), any()))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(false));
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    /** 内部截图凭据不能拿来播放历史会话。 */
    @Test
    void snapshotPurposeCannotAuthorizePlaybackOperation() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        String token = purposeToken(op, "snapshot", null);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    /** 平台内部只消费会话编号，通用响应不应签发匿名播放凭据。 */
    @Test
    void internalSessionResponseDoesNotExposePlayCredentials() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        assertTrue(service.session(op.getId()).getPlayUrls().isEmpty());
    }

    private VideoOperation readyCredentialOperation(VideoOperation.Kind kind) {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        var op = store.get(session.getId());
        op.setKind(kind);
        op.setState(VideoOperation.State.READY);
        op.setDeadline(Long.MAX_VALUE);
        op.setPlayUrls(Map.of("flv", "http://127.0.0.1:8080/rtp/" + LIVE_STREAM + ".live.flv"));
        return op;
    }

    private String purposeToken(VideoOperation op, String purpose, Long userId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", op.getId()); claims.put("aud", "iot-video-play");
        claims.put("tenant", op.getTenantId()); claims.put("purpose", purpose);
        claims.put("node", op.getMediaServerId()); claims.put("channel", op.getChannelId());
        claims.put("device", op.getDeviceId()); claims.put("kind", op.getKind().name());
        claims.put("exp", java.time.Instant.now().getEpochSecond() + 60);
        if (userId != null) claims.put("user", userId);
        return cn.hutool.jwt.JWTUtil.createToken(claims, props.getHookSecret().getBytes(StandardCharsets.UTF_8));
    }

    private String browserToken(VideoOperation op, Long userId) {
        String url = service.browserPlaybackSession(op.getId(), userId).getPlayUrls().get("flv");
        return url.substring(url.indexOf("?token=") + 7);
    }

    /** 转码内部取流也必须走用途鉴权，派生播放不能返回裸地址。 */
    @Test
    void transcodeInputAndBrowserOutputRequireBoundCredentials() {
        var viewer = service.acquireViewer(3L, "transcode-client", "transcode-request", 20L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        op.setDeadline(Long.MAX_VALUE);
        node.setTranscodeSuffix("_h264");
        when(zlm.addTranscodeSource(any(), anyString(), anyString())).thenReturn("ffmpeg-key");
        var security = mock(com.mlr.framework.security.core.service.SecurityFrameworkService.class);
        when(security.hasPermission(anyString())).thenReturn(true);
        var controller = new com.mlr.module.iot.controller.admin.video.runtime.VideoRuntimeController(
                service, mock(com.mlr.module.iot.service.video.broadcast.VideoBroadcastService.class),
                mock(com.mlr.module.iot.service.video.broadcast.VideoTalkService.class), security);
        com.mlr.framework.security.core.util.SecurityFrameworkUtils.setLoginUser(
                new com.mlr.framework.security.core.LoginUser().setId(20L).setUserType(2).setTenantId(1L), new org.springframework.mock.web.MockHttpServletRequest());
        try {
            var output = controller.transcodeStart(op.getId(), viewer.getLeaseId()).getCheckedData();
            var input = ArgumentCaptor.forClass(String.class);
            var destination = ArgumentCaptor.forClass(String.class);
            verify(zlm).addTranscodeSource(eq(node), input.capture(), destination.capture());
            assertTrue(input.getValue().contains("token="), "转码原流读取缺少用途凭据");
            assertTrue(destination.getValue().contains("token="), "转码发布缺少独立用途凭据");
            assertFalse(output.isEmpty());
            assertTrue(output.values().stream().allMatch(url -> url.contains("token=")),
                    "派生播放不得返回裸地址");
            String readToken = urlToken(input.getValue()), publishToken = urlToken(destination.getValue());
            String browserToken = urlToken(output.values().iterator().next());
            String target = op.getTranscode().getStream();
            assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", op.getStream(), readToken));
            assertDoesNotThrow(() -> service.authorizeTranscodePublish(props.getHookSecret(), 4L, "rtp", target, publishToken));
            service.mediaHook(props.getHookSecret(), 4L, "rtp", target, true);
            assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", target, browserToken));
            assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", target, publishToken));
            assertThrows(ServiceException.class, () -> service.authorizeTranscodePublish(props.getHookSecret(), 4L, "rtp", target, readToken));
            assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", op.getStream(), browserToken));
            assertNull(service.gbPublishKind(4L, target), "派生流不能走匿名国标推流白名单");
            when(permissions.hasAnyPermissions(20L, "iot:video-channel:preview"))
                    .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(false));
            assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", target, browserToken));
            assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", op.getStream(), readToken));
            assertThrows(ServiceException.class, () -> service.authorizeTranscodePublish(props.getHookSecret(), 4L, "rtp", target, publishToken));
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    /** 派生媒体资源必须计入既有运行额度，不能无界追加。 */
    @Test
    void transcodeCannotBypassExistingOperationLimit() {
        var viewer = service.acquireViewer(3L, "quota-client", "quota-request", 20L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        op.setDeadline(Long.MAX_VALUE);
        node.setTranscodeSuffix("_h264");
        props.setMaxOperations(store.operations().size());
        assertThrows(ServiceException.class, () -> service.startTranscode(op.getId(), viewer.getLeaseId(), 20L));
        assertNull(op.getTranscode());
        assertNull(op.getViewers().get(viewer.getLeaseId()).getTranscodeGeneration());
        verify(zlm, never()).addTranscodeSource(any(), anyString(), anyString());
    }

    /** 派生资源必须可追溯父代次，派生离流不得误伤仍在使用的原流。 */
    @Test
    void transcodeRegistersDerivedStreamWithoutReplacingOrFailingParent() {
        var viewer = service.acquireViewer(3L, "mapping-client", "mapping-request", 20L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        op.setDeadline(Long.MAX_VALUE);
        node.setTranscodeSuffix("_h264");
        String original = op.getStream();
        service.startTranscode(op.getId(), viewer.getLeaseId(), 20L);
        String target = op.getTranscode().getStream();
        assertNotEquals(original, target);
        assertEquals(op.getId(), store.streamOwner(target), "派生流缺少可信父会话映射");
        assertEquals(original, store.get(op.getId()).getStream());
        service.mediaHook(props.getHookSecret(), 4L, "rtp", target, false);
        assertEquals(VideoOperation.State.READY, store.get(op.getId()).getState());
        assertEquals(op.getId(), store.streamOwner(original));
    }

    private String urlToken(String url) {
        return java.net.URLDecoder.decode(url.substring(url.indexOf("token=") + 6).split("&")[0], StandardCharsets.UTF_8);
    }

    @Test
    void transcodeRequiresConfiguredEnabledNodePortsBeforeClaim() {
        var viewer = service.acquireViewer(3L, "ports-client", "ports-request", 20L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY); op.setDeadline(Long.MAX_VALUE);
        node.setTranscodeSuffix("_h264");
        node.setRtspPort(null);
        assertThrows(ServiceException.class, () -> service.startTranscode(op.getId(), viewer.getLeaseId(), 20L));
        node.setRtspPort(554); node.setRtmpPort(0);
        assertThrows(ServiceException.class, () -> service.startTranscode(op.getId(), viewer.getLeaseId(), 20L));
        node.setRtmpPort(1935); node.setEnabled(false);
        assertThrows(ServiceException.class, () -> service.startTranscode(op.getId(), viewer.getLeaseId(), 20L));
        assertNull(op.getTranscode());
        assertNull(op.getViewers().get(viewer.getLeaseId()).getTranscodeGeneration());
        assertEquals(1, store.resourceOperations());
        assertEquals(Map.of(op.getStream(), op.getId()), store.streams);
        verify(zlm, never()).addTranscodeSource(any(), anyString(), anyString());
        verify(zlm, never()).findTranscodeKey(any(), anyString());
    }

    @Test
    void transcodeRequiresLeaseAndRejectsLegacyEntry() {
        var viewer = service.acquireViewer(3L, "owner-client", "owner-request", 20L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY); op.setDeadline(Long.MAX_VALUE);
        node.setTranscodeSuffix("_h264");
        assertThrows(ServiceException.class, () -> service.startTranscode(op.getId()));
        assertThrows(ServiceException.class, () -> service.stopTranscode(op.getId()));
        assertThrows(ServiceException.class, () -> service.startTranscode(op.getId(), viewer.getLeaseId(), 21L));
        verify(zlm, never()).addTranscodeSource(any(), anyString(), anyString());
    }

    @Test
    void lateRtpTimeoutPreservesPublishedPreview() {
        var viewer = service.acquireViewer(3L, "first-client", "first-request", 20L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY);
        store.save(op);
        when(zlm.sourceAbsent(node, "rtp", op.getStream())).thenReturn(false);

        service.rtpTimeoutHook(props.getHookSecret(), node.getId(), op.getStream());

        verify(zlm).sourceAbsent(node, "rtp", op.getStream());
        assertEquals(VideoOperation.State.READY, store.get(op.getId()).getState());
        verify(zlm, never()).close(any(), anyString());
    }

    @Test
    void transcodeStopReleasesOnlyCallerAndProtectsParent() {
        var first = service.acquireViewer(3L, "first-client", "first-request", 20L);
        var op = store.get(first.getSessionId());
        op.setState(VideoOperation.State.READY); op.setDeadline(Long.MAX_VALUE);
        when(zlm.sourceAbsent(node, "rtp", op.getStream())).thenReturn(false);
        var second = service.acquireViewer(3L, "second-client", "second-request", 21L);
        node.setTranscodeSuffix("_h264");
        when(zlm.addTranscodeSource(any(), anyString(), anyString())).thenReturn("shared-key");
        service.startTranscode(op.getId(), first.getLeaseId(), 20L);
        service.startTranscode(op.getId(), second.getLeaseId(), 21L);
        String target = op.getTranscode().getStream();
        service.stopTranscode(op.getId(), first.getLeaseId(), 20L);
        assertNotNull(op.getTranscode());
        assertNull(op.getViewers().get(first.getLeaseId()).getTranscodeGeneration());
        assertNotNull(op.getViewers().get(second.getLeaseId()).getTranscodeGeneration());
        assertFalse(service.noneReaderHook(props.getHookSecret(), 4L, "rtp", target));
        assertEquals(VideoOperation.State.READY, op.getState());
        verify(zlm, never()).deleteTranscodeSource(any(), anyString());
        service.rtpTimeoutHook(props.getHookSecret(), 4L, target);
        assertEquals(VideoOperation.State.READY, op.getState());
        service.stopTranscode(op.getId(), second.getLeaseId(), 21L);
        verify(zlm).deleteTranscodeSource(node, "shared-key");
        verify(zlm).closeStream(node, "rtp", target);
        assertNull(op.getTranscode());
        assertNull(store.streamOwner(target));
        assertEquals(VideoOperation.State.READY, op.getState());
        assertEquals(op.getId(), store.streamOwner(op.getStream()));
        verify(zlm, never()).close(any(), anyString());
    }

    @Test
    void transcodeStopDuringLaunchDeletesLateKeyWithoutParentCleanup() {
        var viewer = service.acquireViewer(3L, "late-client", "late-request", 20L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY); op.setDeadline(Long.MAX_VALUE);
        node.setTranscodeSuffix("_h264");
        when(zlm.addTranscodeSource(any(), anyString(), anyString())).thenAnswer(invocation -> {
            service.stopTranscode(op.getId(), viewer.getLeaseId(), 20L);
            assertNotNull(op.getTranscode(), "未得到启动结果前不能释放派生映射");
            return "late-key";
        });
        assertThrows(ServiceException.class, () -> service.startTranscode(op.getId(), viewer.getLeaseId(), 20L));
        verify(zlm).deleteTranscodeSource(node, "late-key");
        assertNull(op.getTranscode());
        assertEquals(VideoOperation.State.READY, op.getState());
        verify(zlm, never()).close(any(), anyString());
    }

    @Test
    void transcodeUnknownLaunchCannotReleaseAliasAtDeadline() {
        var viewer = service.acquireViewer(3L, "unknown-client", "unknown-request", 20L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY); op.setDeadline(Long.MAX_VALUE);
        node.setTranscodeSuffix("_h264");
        when(zlm.addTranscodeSource(any(), anyString(), anyString())).thenThrow(new IllegalStateException("响应超时"));
        service.startTranscode(op.getId(), viewer.getLeaseId(), 20L);
        var child = op.getTranscode();
        child.setLaunchDeadline(System.currentTimeMillis() - 1);
        service.stopTranscode(op.getId(), viewer.getLeaseId(), 20L);
        assertSame(child, op.getTranscode());
        assertEquals(op.getId(), store.streamOwner(child.getStream()));
        assertTrue(child.isCreationPending());
        assertEquals(2, store.resourceOperations());
        when(zlm.findTranscodeKey(node, child.getDestination())).thenReturn("recovered-key");
        child.setCleanupRunning(true); child.setNextCheckAt(System.currentTimeMillis() - 1);
        service.sweep();
        verify(zlm).deleteTranscodeSource(node, "recovered-key");
        assertNull(op.getTranscode());
        assertEquals(VideoOperation.State.READY, op.getState());
    }

    @Test
    void transcodeRecoveryCannotOverwriteConcurrentLaunchKey() {
        var viewer = service.acquireViewer(3L, "race-client", "race-request", 20L);
        var op = store.get(viewer.getSessionId());
        op.setState(VideoOperation.State.READY); op.setDeadline(Long.MAX_VALUE);
        node.setTranscodeSuffix("_h264");
        when(zlm.findTranscodeKey(any(), anyString())).thenAnswer(invocation -> {
            // 模拟锁外查询期间另一个启动任务已持久回写结果，查询仍返回旧空快照。
            op.getTranscode().setKey("concurrent-key");
            op.getTranscode().setCreationPending(false);
            return null;
        });
        service.startTranscode(op.getId(), viewer.getLeaseId(), 20L);
        assertEquals("concurrent-key", op.getTranscode().getKey());
        assertFalse(op.getTranscode().isCreationPending());
        service.stopTranscode(op.getId(), viewer.getLeaseId(), 20L);
        verify(zlm).deleteTranscodeSource(node, "concurrent-key");
        assertNull(op.getTranscode());
        assertEquals(VideoOperation.State.READY, op.getState());
    }

    /** 同租户另一位有权限用户也可观看原会话，签发身份是实际调用者。 */
    @Test
    void browserCredentialsPreserveTenantSharingAndBindActualUser() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        String first = browserToken(op, 10L), second = browserToken(op, 20L);
        assertEquals(10L, cn.hutool.jwt.JWTUtil.parseToken(first).getPayloads().getLong("user"));
        assertEquals(20L, cn.hutool.jwt.JWTUtil.parseToken(second).getPayloads().getLong("user"));
        assertEquals("browser", cn.hutool.jwt.JWTUtil.parseToken(second).getPayload("purpose"));
        assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, second));
        verify(permissions, atLeastOnce()).hasAnyPermissions(20L, "iot:video-channel:playback");
        assertTrue(service.session(op.getId()).getPlayUrls().isEmpty());
    }

    @Test
    void browserDownloadUsesCurrentDownloadPermission() {
        var op = readyCredentialOperation(VideoOperation.Kind.DOWNLOAD);
        String token = browserToken(op, 20L);
        clearInvocations(permissions);
        assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        verify(permissions).hasAnyPermissions(20L, "iot:video-channel:download");
    }

    /** 对讲收听沿用广播权限，凭据绑定用户并在媒体鉴权时重新核权。 */
    @Test
    void browserTalkUsesCurrentBroadcastPermissionAndRejectsRevocation() {
        var op = readyCredentialOperation(VideoOperation.Kind.TALK);
        String token = browserToken(op, 20L);
        clearInvocations(permissions);
        assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        verify(permissions).hasAnyPermissions(20L, "iot:video-channel:broadcast");
        assertTrue(service.session(op.getId()).getPlayUrls().isEmpty());
        when(permissions.hasAnyPermissions(eq(20L), any()))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(false));
        assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        assertThrows(ServiceException.class, () -> service.browserPlaybackSession(op.getId(), 20L));
    }

    /** 启动入口和后续状态刷新都必须为实际登录用户签发收听凭据。 */
    @Test
    void controllerTalkStartAndRefreshBindCurrentBrowserUser() {
        var op = readyCredentialOperation(VideoOperation.Kind.TALK);
        var security = mock(com.mlr.framework.security.core.service.SecurityFrameworkService.class);
        when(security.hasPermission(anyString())).thenReturn(true);
        var talks = mock(com.mlr.module.iot.service.video.broadcast.VideoTalkService.class);
        var internal = service.session(op.getId());
        when(talks.start(3L)).thenReturn(internal);
        var controller = new com.mlr.module.iot.controller.admin.video.runtime.VideoRuntimeController(
                service, mock(com.mlr.module.iot.service.video.broadcast.VideoBroadcastService.class), talks, security);
        com.mlr.framework.security.core.util.SecurityFrameworkUtils.setLoginUser(
                new com.mlr.framework.security.core.LoginUser().setId(20L).setUserType(2).setTenantId(1L), new org.springframework.mock.web.MockHttpServletRequest());
        try {
            assertNotNull(controller.talkStart(3L).getCheckedData().getPlayUrls().get("flv"));
            for (var response : List.of(controller.talkStart(3L).getCheckedData(),
                    controller.session(op.getId()).getCheckedData())) {
                String url = response.getPlayUrls().get("flv");
                assertNotNull(url);
                String token = url.substring(url.indexOf("?token=") + 7);
                assertEquals(20L, cn.hutool.jwt.JWTUtil.parseToken(token).getPayloads().getLong("user"));
                assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
            }
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void browserSigningRejectsMissingUserPreviewAndForeignTenant() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        assertThrows(ServiceException.class, () -> service.browserPlaybackSession(op.getId(), null));
        TenantContextHolder.setTenantId(2L);
        assertThrows(ServiceException.class, () -> service.browserPlaybackSession(op.getId(), 10L));
        TenantContextHolder.setTenantId(1L);
        op.setKind(VideoOperation.Kind.PREVIEW);
        assertThrows(ServiceException.class, () -> service.browserPlaybackSession(op.getId(), 10L));
    }

    @Test
    void browserCredentialRefreshRejectsRevokedPermission() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        when(permissions.hasAnyPermissions(eq(10L), any()))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(false));
        assertThrows(ServiceException.class, () -> service.browserPlaybackSession(op.getId(), 10L));
    }

    @Test
    void browserStatusKeepsNonReadyStatesWithoutCredentials() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        for (var state : List.of(VideoOperation.State.STARTING, VideoOperation.State.FAILED, VideoOperation.State.STOPPING)) {
            op.setState(state);
            var response = service.browserPlaybackSession(op.getId(), 10L);
            assertEquals(state.name(), response.getState());
            assertTrue(response.getPlayUrls().isEmpty());
        }
    }

    /** 原状态查询入口用实际登录用户刷新浏览器凭据，不能漏接而一直返回空地址。 */
    @Test
    void controllerSessionRefreshBindsCurrentBrowserUser() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        var security = mock(com.mlr.framework.security.core.service.SecurityFrameworkService.class);
        when(security.hasPermission(anyString())).thenReturn(true);
        var controller = new com.mlr.module.iot.controller.admin.video.runtime.VideoRuntimeController(
                service, mock(com.mlr.module.iot.service.video.broadcast.VideoBroadcastService.class),
                mock(com.mlr.module.iot.service.video.broadcast.VideoTalkService.class), security);
        org.springframework.security.core.context.SecurityContextHolder.setContext(
                org.springframework.security.core.context.SecurityContextHolder.createEmptyContext());
        com.mlr.framework.security.core.util.SecurityFrameworkUtils.setLoginUser(
                new com.mlr.framework.security.core.LoginUser().setId(20L).setUserType(2).setTenantId(1L), new org.springframework.mock.web.MockHttpServletRequest());
        try {
            String url = controller.session(op.getId()).getCheckedData().getPlayUrls().get("flv");
            String token = url.substring(url.indexOf("?token=") + 7);
            assertEquals(20L, cn.hutool.jwt.JWTUtil.parseToken(token).getPayloads().getLong("user"));
            assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void browserAuthorizationFailsClosedOnPermissionRpcFailureAndRestoresContext() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        String token = browserToken(op, 10L);
        TenantContextHolder.setTenantId(9L); TenantContextHolder.setIgnore(true);
        when(permissions.hasAnyPermissions(eq(10L), any())).thenReturn(null);
        assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        when(permissions.hasAnyPermissions(eq(10L), any()))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.error(500, "权限查询失败"));
        assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        doThrow(new IllegalStateException("权限服务不可用")).when(permissions).hasAnyPermissions(eq(10L), any());
        assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        assertEquals(9L, TenantContextHolder.getTenantId());
        assertTrue(TenantContextHolder.isIgnore());
    }

    /** 即使重新合法签名，错误用途、身份或资源绑定也不能通过合同校验。 */
    @Test
    void purposeAuthorizationRejectsWrongIdentityPurposeAndResourceClaims() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        String token = browserToken(op, 10L);
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("user", 0L); changes.put("purpose", "snapshot"); changes.put("kind", "DOWNLOAD");
        changes.put("channel", 99L); changes.put("device", 99L); changes.put("node", 99L);
        changes.put("tenant", 2L); changes.put("aud", "iot-video-snapshot");
        for (var change : changes.entrySet()) {
            Map<String, Object> claims = new HashMap<>(cn.hutool.jwt.JWTUtil.parseToken(token).getPayloads());
            claims.put(change.getKey(), change.getValue());
            String invalid = cn.hutool.jwt.JWTUtil.createToken(claims, props.getHookSecret().getBytes(StandardCharsets.UTF_8));
            assertThrows(ServiceException.class,
                    () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, invalid), change.getKey());
        }
        assertThrows(ServiceException.class, () -> service.authorizePlay(
                props.getHookSecret(), 4L, "rtp", LIVE_STREAM, purposeToken(op, "browser", null)));
    }

    @Test
    void purposeAuthorizationRejectsDeletedOrMovedCurrentResources() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        String token = browserToken(op, 10L);
        configuredChannel.setDeleted(true);
        assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        configuredChannel.setDeleted(false); configuredChannel.setDeviceId(99L);
        assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        configuredChannel.setDeviceId(2L); configuredDevice.setTenantId(2L);
        assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        configuredDevice.setTenantId(1L); configuredDevice.setDeleted(true);
        assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    @Test
    void browserAuthorizationRechecksStopAfterSlowPermissionRpc() throws Exception {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        String token = browserToken(op, 10L);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var proceed = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            assertTrue(proceed.await(5, java.util.concurrent.TimeUnit.SECONDS));
            return com.mlr.framework.common.pojo.CommonResult.success(true);
        }).when(permissions).hasAnyPermissions(eq(10L), any());
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var authorization = executor.submit(() -> {
                try { service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token); }
                finally { TenantContextHolder.clear(); }
            });
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            service.stop(op.getId());
            proceed.countDown();
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> authorization.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertInstanceOf(ServiceException.class, failure.getCause());
        } finally {
            proceed.countDown(); executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test
    void browserAuthorizationRechecksExpiryAndGenerationAfterPermissionRpc() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        String token = browserToken(op, 10L);
        for (boolean expired : List.of(true, false)) {
            op.setDeadline(Long.MAX_VALUE); store.streams.put(LIVE_STREAM, op.getId());
            doAnswer(call -> {
                if (expired) op.setDeadline(System.currentTimeMillis() - 1);
                else store.streams.put(LIVE_STREAM, "新媒体代次");
                return com.mlr.framework.common.pojo.CommonResult.success(true);
            }).when(permissions).hasAnyPermissions(eq(10L), any());
            assertThrows(ServiceException.class,
                    () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        }
    }

    /** 无登录态的内部截图仍可取有效实时流，但不得变成浏览器或历史回放凭据。 */
    @Test
    void snapshotPurposeNeedsNoLoginButRejectsExpiredOrChangedSession() {
        var op = readyCredentialOperation(VideoOperation.Kind.PREVIEW);
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        String token = VideoRuntimeService.snapshotPlayToken(op, props);
        assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        verifyNoInteractions(permissions);
        assertTrue(service.session(op.getId()).getPlayUrls().isEmpty());
        op.setDeadline(System.currentTimeMillis() - 1);
        assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        assertThrows(ServiceException.class, () -> VideoRuntimeService.snapshotPlayToken(op, props));
        op.setDeadline(Long.MAX_VALUE); op.setKind(VideoOperation.Kind.PLAYBACK);
        assertThrows(ServiceException.class, () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        assertThrows(ServiceException.class, () -> VideoRuntimeService.snapshotPlayToken(op, props));
    }

    @Test
    void playTokenIsBoundToReadySessionAndRevokedByStop() {
        var op = readyCredentialOperation(VideoOperation.Kind.PLAYBACK);
        String token = browserToken(op, 10L);
        assertDoesNotThrow(() -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 9L, "rtp", LIVE_STREAM, token));
        service.stop(op.getId());
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    /**
     * 截图内部拉流使用明确用途的凭据，不对回环地址整体放行。
     *
     * <p>dev 实机：截图地址不带令牌，节点内部 ffmpeg 拉流被 on_play 拒绝，封面与告警抓图恒失败。
     */
    @Test
    void internalPlayTokenPassesPlayAuthorizationForReadySession() {
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        service.mediaHook(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, true);
        service.sipResult(
                new VideoGatewayEvent()
                        .setRegistrationId("registration")
                        .setGatewayId("gateway")
                        .setTenantId(1L)
                        .setDeviceId(2L)
                        .setRequestId(session.getId())
                        .setType(VideoGatewayEvent.Type.SIP_ACCEPTED));
        String token = VideoRuntimeService.snapshotPlayToken(store.get(session.getId()), props);
        assertDoesNotThrow(
                () -> service.authorizePlay(props.getHookSecret(), 4L, "rtp", LIVE_STREAM, token));
    }

    @Test
    void failedHookConfigurationDoesNotLeaveImaginarySipCleanup() {
        doThrow(new IllegalStateException("配置缺失")).when(zlm).verifyHooks(any());
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        assertEquals("FAILED", session.getState());
        assertFalse(store.get(session.getId()).isCleanupRequired());
        verifyNoInteractions(bus);
        verify(zlm, never()).open(any(), anyString(), anyString(), anyString());
    }

    @Test
    void safetyStopBypassesCapacityButOtherOperationsDoNot() {
        props.setMaxOperations(1);
        service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        assertThrows(
                ServiceException.class,
                () -> service.ptz(new VideoRuntimeReqVO().setChannelId(3L).setCommand("UP")));
        assertDoesNotThrow(
                () -> service.ptz(new VideoRuntimeReqVO().setChannelId(3L).setCommand("STOP")));
    }

    @Test
    void alreadyCleanedFailureCanBeStoppedIdempotently() {
        doThrow(new IllegalStateException("配置缺失")).when(zlm).verifyHooks(any());
        var session = service.preview(new VideoRuntimeReqVO().setChannelId(3L));
        assertEquals("FAILED", session.getState());
        assertEquals("STOPPED", service.stop(session.getId()).getState());
        assertEquals("STOPPED", service.stop(session.getId()).getState());
    }

    @Test
    void lowZoomSpeedStillProducesMotionAndStopZerosAllSpeeds() {
        assertEquals("10", VideoRuntimeService.ptzCode("ZOOM_IN", 1).substring(12, 14));
        assertEquals("A50F0100000000B5", VideoRuntimeService.ptzCode("STOP", 255));
    }

    @Test
    void persistentDownloadRejectsUnverifiedRecorderBeforeAllocatingResources() {
        props.setRecordTasksEnabled(true);
        assertThrows(ServiceException.class, () -> service.download(downloadRequest("download-1")));
        verifyNoInteractions(zlm, bus);
    }

    @Test
    void persistentDownloadRejectsMissingIdempotencyIdentityBeforeAllocation() {
        props.setRecordTasksEnabled(true);
        props.getRecordTaskRecordingVerifiedNodes().add(4L);
        assertThrows(ServiceException.class, () -> service.download(downloadRequest(null)));
        verifyNoInteractions(zlm, bus);
    }

    @Test
    void persistentDownloadSavesTrustedMappingBeforeOpeningRtp() {
        props.setRecordTasksEnabled(true);
        props.getRecordTaskRecordingVerifiedNodes().add(4L);
        var ledger = mock(com.mlr.module.iot.service.video.recordtask.VideoRecordTaskService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "recordTasks", ledger);
        when(ledger.prepareDeviceDownload(any(), anyString(), eq(4L), eq("rtp"), anyString(), anyString()))
                .thenAnswer(invocation -> {
                    var task = new com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskDO();
                    task.setId(100L); task.setOperationId(invocation.getArgument(1));
                    task.setTenantId(1L); task.setChannelId(3L); task.setState("ACCEPTED");
                    return task;
                });
        when(ledger.beginDeviceSubmission(eq(1L), anyString())).thenReturn(true);
        var session = service.download(downloadRequest("download-1"));
        assertEquals(100L, session.getRecordTaskId());
        var ordered = inOrder(ledger, zlm, bus);
        ordered.verify(ledger).prepareDeviceDownload(any(), anyString(), eq(4L), eq("rtp"), anyString(), anyString());
        ordered.verify(zlm).verifyHooks(node);
        ordered.verify(zlm).open(eq(node), anyString(), anyString(), eq("UDP"));
        var op = store.get(session.getId());
        assertTrue(op.getStream().endsWith("_task_" + op.getId()));
        assertTrue(op.isDownloadRecordingRequested());
    }

    @Test
    void persistentDownloadDuplicateReturnsOriginalTaskWithoutSendingInvite() {
        props.setRecordTasksEnabled(true);
        var ledger = mock(com.mlr.module.iot.service.video.recordtask.VideoRecordTaskService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "recordTasks", ledger);
        var original = new com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskDO();
        original.setId(100L); original.setOperationId("已过期媒体会话"); original.setState("FINALIZING");
        original.setChannelId(3L); original.setTenantId(1L);
        when(ledger.findDeviceDownload(any())).thenReturn(original);
        var session = service.download(downloadRequest("download-1"));
        assertEquals(100L, session.getRecordTaskId());
        assertEquals("FINALIZING", session.getRecordTaskState());
        assertEquals("STARTING", session.getState());
        verifyNoInteractions(zlm, bus);
    }

    private VideoRuntimeReqVO downloadRequest(String requestId) {
        return new VideoRuntimeReqVO().setChannelId(3L).setRequestId(requestId)
                .setStartTime(java.time.LocalDateTime.now().minusMinutes(2))
                .setEndTime(java.time.LocalDateTime.now().minusMinutes(1));
    }
    @Test void deviceAudioCloseFailureKeepsCleanupAndOriginalSessionUntilConfirmed() {
        var audio = mock(com.mlr.module.iot.service.video.camera.VideoCameraAudio.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "cameraAudio", audio);
        var response = service.talk(new VideoRuntimeReqVO().setChannelId(3L));
        var op = store.get(response.getId());
        op.setCameraAudioSessionId("123").setByeConfirmed(true);
        doThrow(new IllegalStateException()).when(audio).stop(op);
        service.stop(op.getId());
        assertTrue(op.isCleanupRequired()); assertEquals("123", op.getCameraAudioSessionId());
        doNothing().when(audio).stop(op);
        service.stop(op.getId());
        assertFalse(op.isCleanupRequired()); assertNull(op.getCameraAudioSessionId());
    }
}
