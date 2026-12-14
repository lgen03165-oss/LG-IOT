package com.mlr.module.iot.service.video.snapshot;

import cn.hutool.jwt.JWTUtil;

import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.mysql.video.alarm.VideoAlarmMapper;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;
import com.mlr.module.iot.service.video.runtime.VideoZlmClient;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 截图：节点内部拉流要带上会话播放令牌。 */
class VideoSnapshotServiceTest {

    /**
     * dev 实机：截图地址不带令牌，节点内部 ffmpeg 拉 rtsp 回环流时被 on_play 拒绝（ffmpeg 退出码 8），
     * 封面每 30 秒失败一次，告警抓图也恒失败。
     */
    @Test
    void channelSnapshotPassesSessionPlayToken() {
        VideoRuntimeProperties props = new VideoRuntimeProperties();
        props.setHookSecret("01234567890123456789012345678901");
        VideoOperation op = new VideoOperation();
        op.setId("session-1");
        op.setKind(VideoOperation.Kind.PREVIEW);
        op.setState(VideoOperation.State.READY);
        op.setTenantId(1L);
        op.setChannelId(2L);
        op.setDeviceId(11L);
        op.setGatewayId("gateway-1");
        op.setRegistrationId("generation-1");
        op.setMediaServerId(3L);
        op.setStream("34020000001320000088_34020000001320000008");
        op.setDeadline(Long.MAX_VALUE);
        VideoRuntimeStore store = mock(VideoRuntimeStore.class);
        when(store.operations()).thenReturn(List.of(op));
        when(store.get(op.getId())).thenReturn(op);
        when(store.binding(11L)).thenReturn(new VideoRuntimeStore.Binding(11L, 1L, "gateway-1",
                Long.MAX_VALUE, "generation-1", "UDP", "127.0.0.1", 5060));
        when(store.locked(anyString(), any())).thenAnswer(call -> ((java.util.function.Supplier<?>) call.getArgument(1)).get());
        VideoChannelDO channel = new VideoChannelDO();
        channel.setId(2L);
        channel.setTenantId(1L);
        VideoChannelMapper channels = mock(VideoChannelMapper.class);
        when(channels.selectById(2L)).thenReturn(channel);
        when(channels.updateSnapshot(eq(2L), eq(1L), anyString(), any(), anyString())).thenReturn(1);
        VideoMediaServerDO node = new VideoMediaServerDO();
        VideoMediaServerService nodes = mock(VideoMediaServerService.class);
        when(nodes.getMediaServer(3L)).thenReturn(node);
        VideoZlmClient media = mock(VideoZlmClient.class);
        when(media.snapshot(any(), anyString(), anyString(), anyInt(), any())).thenReturn(new byte[] {(byte) 0xFF, (byte) 0xD8});
        VideoSnapshotFiles files = mock(VideoSnapshotFiles.class);
        when(files.createFile(any(byte[].class), anyString())).thenReturn("http://files/snap.jpg");

        VideoSnapshotService service =
                new VideoSnapshotService(store, channels, mock(VideoAlarmMapper.class), nodes, media, files, props);
        assertEquals("http://files/snap.jpg", service.captureChannel(2L));
        verify(channels).updateSnapshot(eq(2L), eq(1L), eq("http://files/snap.jpg"), any(java.time.LocalDateTime.class), anyString());
        verify(channels, org.mockito.Mockito.never()).updateById(any(VideoChannelDO.class));

        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(media).snapshot(eq(node), eq("rtp"), eq(op.getStream()), anyInt(), token.capture());
        assertNotNull(token.getValue(), "截图必须带播放令牌，否则节点内部拉流被 on_play 拒绝");
        assertTrue(JWTUtil.verify(token.getValue(), props.getHookSecret().getBytes(StandardCharsets.UTF_8)));
        assertEquals("session-1", JWTUtil.parseToken(token.getValue()).getPayload("sub"));
        assertEquals("snapshot", JWTUtil.parseToken(token.getValue()).getPayload("purpose"));
        org.junit.jupiter.api.Assertions.assertNull(JWTUtil.parseToken(token.getValue()).getPayload("user"));
    }
    /** 媒体等待期间失效或替换的来源不能成为新封面。 */
    @Test
    void channelSnapshotRejectsChangedSourceAfterMediaReturns() {
        for (String change : List.of("binding", "bindingMissing", "bindingExpired", "uploadStopped", "uploadBinding",
                "removed", "stopped", "stream", "node", "app", "registration", "empty")) {
            var op = new VideoOperation();
            op.setId("preview-1"); op.setKind(VideoOperation.Kind.PREVIEW);
            op.setState(VideoOperation.State.READY); op.setTenantId(1L); op.setChannelId(2L);
            op.setDeviceId(11L); op.setDeadline(Long.MAX_VALUE);
            op.setGatewayId("gateway-1");
            op.setMediaServerId(3L); op.setStream("live-1"); op.setRegistrationId("generation-1");
            var store = mock(VideoRuntimeStore.class);
            when(store.operations()).thenReturn(List.of(op));
            when(store.locked(anyString(), any())).thenAnswer(call -> ((java.util.function.Supplier<?>) call.getArgument(1)).get());
            when(store.get(op.getId())).thenAnswer(call -> "removed".equals(change) ? null : op);
            when(store.binding(11L)).thenReturn(new VideoRuntimeStore.Binding(11L, 1L, "gateway-1",
                    Long.MAX_VALUE, "generation-1", "UDP", "127.0.0.1", 5060));
            var channel = new VideoChannelDO(); channel.setId(2L); channel.setTenantId(1L);
            var channels = mock(VideoChannelMapper.class);
            when(channels.selectById(2L)).thenReturn(channel);
            var media = mock(VideoZlmClient.class);
            when(media.snapshot(any(), anyString(), anyString(), anyInt(), any())).thenAnswer(call -> {
                switch (change) {
                    case "binding" -> when(store.binding(11L)).thenReturn(new VideoRuntimeStore.Binding(
                            11L, 1L, "gateway-1", Long.MAX_VALUE, "generation-2", "UDP", "127.0.0.1", 5060));
                    case "bindingMissing" -> when(store.binding(11L)).thenReturn(null);
                    case "bindingExpired" -> when(store.binding(11L)).thenReturn(new VideoRuntimeStore.Binding(
                            11L, 1L, "gateway-1", 0, "generation-1", "UDP", "127.0.0.1", 5060));
                    case "stopped" -> op.setState(VideoOperation.State.STOPPED);
                    case "stream" -> op.setStream("live-2");
                    case "node" -> op.setMediaServerId(4L);
                    case "app" -> op.setSourceApp("replaced");
                    case "registration" -> op.setRegistrationId("generation-2");
                    default -> { }
                }
                return "empty".equals(change) ? new byte[0] : new byte[] {1, 2};
            });
            var nodes = mock(VideoMediaServerService.class);
            when(nodes.getMediaServer(3L)).thenReturn(new VideoMediaServerDO());
            var files = mock(VideoSnapshotFiles.class);
            when(files.createFile(any(byte[].class), anyString())).thenAnswer(call -> {
                if ("uploadStopped".equals(change)) op.setState(VideoOperation.State.STOPPED);
                if ("uploadBinding".equals(change)) when(store.binding(11L)).thenReturn(new VideoRuntimeStore.Binding(
                        11L, 1L, "gateway-1", Long.MAX_VALUE, "generation-2", "UDP", "127.0.0.1", 5060));
                return "http://files/stale.jpg";
            });
            var props = new VideoRuntimeProperties();
            props.setHookSecret("01234567890123456789012345678901");
            var service = new VideoSnapshotService(store, channels, mock(VideoAlarmMapper.class), nodes, media, files, props);
            org.junit.jupiter.api.Assertions.assertThrows(com.mlr.framework.common.exception.ServiceException.class,
                    () -> service.captureChannel(2L), change);
            verify(media).snapshot(any(), anyString(), anyString(), anyInt(), any());
            if (change.startsWith("upload")) verify(files).createFile(any(byte[].class), anyString());
            else org.mockito.Mockito.verifyNoInteractions(files);
            verify(channels, org.mockito.Mockito.never()).updateById(any(VideoChannelDO.class));
        }
    }

    /** 历史回放不能冒充同通道现场图。 */
    @Test
    void alarmSnapshotSkipsPlaybackAndUsesLivePreview() {
        var fixture = new AlarmFixture();
        var playback = fixture.operation("历史", VideoOperation.Kind.PLAYBACK);
        var live = fixture.operation("实时", VideoOperation.Kind.PREVIEW);
        when(fixture.store.operations()).thenReturn(List.of(playback, live));
        fixture.service.captureAlarm(fixture.alarm);
        verify(fixture.media).snapshot(any(), eq("rtp"), eq("实时"), anyInt(), any());
        verify(fixture.media, org.mockito.Mockito.never()).snapshot(any(), anyString(), eq("历史"), anyInt(), any());
    }

    /** 无实时流要有可回查结果，不能永远停在待处理或借回放截图。 */
    @Test
    void noLiveStreamPersistsMissingImageReason() {
        var fixture = new AlarmFixture();
        when(fixture.store.operations()).thenReturn(List.of(fixture.operation("历史", VideoOperation.Kind.PLAYBACK)));
        fixture.service.captureAlarm(fixture.alarm);
        ArgumentCaptor<com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO> updates =
                ArgumentCaptor.forClass(com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO.class);
        verify(fixture.alarms).updateById(updates.capture());
        assertEquals("NO_LIVE_STREAM", ((java.util.Map<?, ?>) updates.getValue().getExtra().get("snapshot")).get("status"));
        verify(fixture.media, org.mockito.Mockito.never()).snapshot(any(), anyString(), anyString(), anyInt(), any());
    }

    @Test
    void verifiedDeviceCapturesAlarmWithoutViewers() {
        var fixture = new AlarmFixture();
        var connection = fixture.enableDeviceSnapshot();
        byte[] image = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xd9};
        when(fixture.camera.snapshot(connection)).thenReturn(image);
        fixture.service.captureAlarm(fixture.alarm);
        assertEquals("SUCCESS", VideoAlarmSnapshotMetadata.snapshot(fixture.alarm).get("status"));
        assertEquals("DEVICE", VideoAlarmSnapshotMetadata.snapshot(fixture.alarm).get("captureSource"));
        assertEquals("http://files/现场.jpg", fixture.alarm.getSnapshotUrl());
        verify(fixture.files).createFile(eq(image), anyString());
        org.mockito.Mockito.verifyNoInteractions(fixture.media, fixture.nodes);
    }

    @Test
    void deviceSnapshotRequiresVerifiedCurrentTenantAndActiveRuntime() {
        for (String denied : List.of("unverified", "tenant", "disabled", "runtime")) {
            var fixture = new AlarmFixture();
            var connection = fixture.enableDeviceSnapshot();
            switch (denied) {
                case "unverified" -> connection.setSnapshotVerified(false);
                case "tenant" -> connection.setTenantId(2L);
                case "disabled" -> fixture.props.getDisabledTenants().add(1L);
                case "runtime" -> fixture.props.setEnabled(false);
            }
            fixture.service.captureAlarm(fixture.alarm);
            assertEquals("NO_LIVE_STREAM", VideoAlarmSnapshotMetadata.snapshot(fixture.alarm).get("status"));
            org.mockito.Mockito.verifyNoInteractions(fixture.camera, fixture.files);
        }
    }

    @Test
    void replacedDeviceCannotPublishSnapshotAndHistoricalAlarmsAreNotRecaptured() {
        var fixture = new AlarmFixture();
        var connection = fixture.enableDeviceSnapshot();
        when(fixture.camera.snapshot(connection)).thenAnswer(call -> {
            var replacement = new VideoChannelDO().setId(2L);
            replacement.setTenantId(1L);
            replacement.setDeviceId(99L);
            when(fixture.channels.selectById(2L)).thenReturn(replacement);
            return new byte[] {1, 2};
        });
        fixture.service.captureAlarm(fixture.alarm);
        assertEquals("FAILED", VideoAlarmSnapshotMetadata.snapshot(fixture.alarm).get("status"));
        fixture.service.captureAlarm(fixture.alarm);
        verify(fixture.camera).snapshot(connection);
        org.mockito.Mockito.verifyNoInteractions(fixture.files);
    }

    /** 服务端接收后排队过久，不截较晚画面冒充当时证据。 */
    @Test
    void expiredSnapshotDoesNotCallMedia() {
        var fixture = new AlarmFixture();
        fixture.alarm.setExtra(java.util.Map.of("snapshot", java.util.Map.of(
                "status", "PENDING", "receivedAt", System.currentTimeMillis() - 20_000)));
        when(fixture.store.operations()).thenReturn(List.of(fixture.operation("实时", VideoOperation.Kind.PREVIEW)));
        fixture.service.captureAlarm(fixture.alarm);
        verify(fixture.media, org.mockito.Mockito.never()).snapshot(any(), anyString(), anyString(), anyInt(), any());
        ArgumentCaptor<com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO> updates =
                ArgumentCaptor.forClass(com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO.class);
        verify(fixture.alarms).updateById(updates.capture());
        assertEquals("EXPIRED", ((java.util.Map<?, ?>) updates.getValue().getExtra().get("snapshot")).get("status"));
    }

    /** 外部收流类型不证明来源实时，未经可信来源映射不得当作现场图。 */
    @Test
    void unverifiedThirdPartyStreamDoesNotBecomeSceneImage() {
        var fixture = new AlarmFixture();
        when(fixture.store.operations()).thenReturn(List.of(fixture.operation("外部收流", VideoOperation.Kind.THIRD_PARTY)));
        fixture.service.captureAlarm(fixture.alarm);
        verify(fixture.media, org.mockito.Mockito.never()).snapshot(any(), anyString(), anyString(), anyInt(), any());
    }

    /** 抓图期间告警被删，完成时不上传无归属图片。 */
    @Test
    void deletedAlarmIsNotUploadedAfterMediaReturns() {
        var fixture = new AlarmFixture();
        when(fixture.store.operations()).thenReturn(List.of(fixture.operation("实时", VideoOperation.Kind.PREVIEW)));
        when(fixture.media.snapshot(any(), anyString(), anyString(), anyInt(), any())).thenAnswer(call -> {
            when(fixture.alarms.selectById(7L)).thenReturn(null);
            return new byte[] {1, 2};
        });
        fixture.service.captureAlarm(fixture.alarm);
        verify(fixture.files, org.mockito.Mockito.never()).createFile(any(byte[].class), anyString());
        verify(fixture.alarms, org.mockito.Mockito.never()).updateById(
                org.mockito.ArgumentMatchers.<com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO>argThat(value -> value.getSnapshotUrl() != null));
    }

    /** 上传之前登记本次原始文件名，提供运维追踪线索，不保证文件服务入库成功。 */
    @Test
    void imageUploadHasPreviouslyRegisteredClaim() {
        var fixture = new AlarmFixture();
        when(fixture.store.operations()).thenReturn(List.of(fixture.operation("实时", VideoOperation.Kind.PREVIEW)));
        org.mockito.Mockito.doAnswer(call -> {
            var update = (com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO) call.getArgument(0);
            fixture.alarm.setExtra(update.getExtra());
            return 1;
        }).when(fixture.alarms).updateById(any(com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO.class));
        when(fixture.files.createFile(any(byte[].class), anyString())).thenAnswer(call -> {
            var snapshot = (java.util.Map<?, ?>) fixture.alarm.getExtra().get("snapshot");
            assertEquals(snapshot.get("fileName"), call.getArgument(1));
            assertNotNull(snapshot.get("captureId"));
            return "http://files/现场.jpg";
        });
        fixture.service.captureAlarm(fixture.alarm);
    }

    /** 已认领任务不得被重复抓图。 */
    @Test
    void claimedAlarmDoesNotRepeatCapture() {
        var fixture = new AlarmFixture();
        fixture.alarm.setExtra(java.util.Map.of("snapshot", java.util.Map.of(
                "status", "PENDING", "receivedAt", System.currentTimeMillis(), "captureId", "原认领")));
        when(fixture.store.operations()).thenReturn(List.of(fixture.operation("实时", VideoOperation.Kind.PREVIEW)));
        fixture.service.captureAlarm(fixture.alarm);
        verify(fixture.media, org.mockito.Mockito.never()).snapshot(any(), anyString(), anyString(), anyInt(), any());
        verify(fixture.files, org.mockito.Mockito.never()).createFile(any(byte[].class), anyString());
    }

    /** 重启遗留任务只收口，不重新调用媒体或文件服务。 */
    @Test
    void restartReconciliationOnlyExpiresPendingResult() {
        var fixture = new AlarmFixture();
        fixture.alarm.setExtra(java.util.Map.of("snapshot", java.util.Map.of(
                "status", "PENDING", "receivedAt", System.currentTimeMillis() - 60_000)));
        when(fixture.alarms.selectSnapshotPendingCandidates(0L, 128)).thenReturn(List.of(fixture.alarm));
        assertEquals(1, fixture.service.expirePendingAlarms(128));
        assertEquals("EXPIRED", VideoAlarmSnapshotMetadata.snapshot(fixture.alarm).get("status"));
        verify(fixture.media, org.mockito.Mockito.never()).snapshot(any(), anyString(), anyString(), anyInt(), any());
        verify(fixture.files, org.mockito.Mockito.never()).createFile(any(byte[].class), anyString());
    }

    /** 旧候选在锁前已终态，不能覆盖也不能算作本轮收口成功。 */
    @Test
    void reconciliationDoesNotCountAlreadyFinalizedCandidate() {
        var fixture = new AlarmFixture();
        fixture.alarm.setExtra(java.util.Map.of("snapshot", java.util.Map.of(
                "status", "PENDING", "receivedAt", System.currentTimeMillis() - 60_000)));
        when(fixture.alarms.selectSnapshotPendingCandidates(0L, 128)).thenReturn(List.of(fixture.alarm));
        var finalized = new com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO();
        finalized.setId(7L);
        finalized.setTenantId(1L);
        finalized.setExtra(java.util.Map.of("snapshot", java.util.Map.of("status", "SUCCESS")));
        when(fixture.alarms.selectSnapshotForUpdate(7L, 1L)).thenReturn(finalized);
        assertEquals(0, fixture.service.expirePendingAlarms(128));
        verify(fixture.alarms, org.mockito.Mockito.never()).updateById(any(com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO.class));
    }

    /** 拒绝结果使用独立短事务；真实连接提交仍需隔离数据库验证。 */
    @Test
    void rejectedCaptureUsesIndependentTransaction() {
        var fixture = new AlarmFixture();
        fixture.service.rejectAlarmCapture(fixture.alarm);
        assertEquals("REJECTED", VideoAlarmSnapshotMetadata.snapshot(fixture.alarm).get("status"));
        verify(fixture.transactions).getTransaction(org.mockito.ArgumentMatchers.argThat(definition ->
                definition.getPropagationBehavior() == org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW));
        verify(fixture.transactions).commit(any());
    }

    /** 专用临时 PostgreSQL：真实事务提交及回滚回调，不访问业务库。 */
    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "IOT_VIDEO_ALARM_ISOLATED_DB", matches = "1")
    void isolatedDatabaseCommitsRejectionAndRollbackDoesNotNotify() throws Exception {
        try (var fixture = new DatabaseFixture()) {
            org.springframework.test.util.ReflectionTestUtils.setField(fixture.alarmService, "snapshotExecutor",
                    (java.util.concurrent.Executor) command -> { throw new java.util.concurrent.RejectedExecutionException("测试队列已满"); });
            Long id = fixture.transaction.execute(status -> fixture.alarmService.recordDeviceAlarm(11L, 2L, null, java.util.Map.of()));
            assertEquals("REJECTED", VideoAlarmSnapshotMetadata.snapshot(fixture.alarms.selectById(id)).get("status"));
            org.mockito.Mockito.clearInvocations(fixture.events, fixture.platform);
            var rolledBack = new java.util.concurrent.atomic.AtomicReference<Long>();
            fixture.transaction.executeWithoutResult(status -> {
                rolledBack.set(fixture.alarmService.recordDeviceAlarm(11L, 2L, null, java.util.Map.of()));
                status.setRollbackOnly();
            });
            org.junit.jupiter.api.Assertions.assertNull(fixture.alarms.selectById(rolledBack.get()));
            verify(fixture.events, org.mockito.Mockito.never()).alarm(any(), any(), any(), any());
            verify(fixture.platform, org.mockito.Mockito.never()).notifyAlarm(any(), any());
        }
    }

    /** 媒体停在锁外时并发处置，claim 与成功图片均不能被处置 SQL 覆盖。 */
    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "IOT_VIDEO_ALARM_ISOLATED_DB", matches = "1")
    void isolatedDatabaseHandlingPreservesConcurrentClaimAndImage() throws Exception {
        try (var fixture = new DatabaseFixture()) {
            var alarm = fixture.pendingAlarm();
            var entered = new java.util.concurrent.CountDownLatch(1);
            var release = new java.util.concurrent.CountDownLatch(1);
            when(fixture.media.snapshot(any(), anyString(), anyString(), anyInt(), any())).thenAnswer(call -> {
                entered.countDown();
                assertTrue(release.await(10, java.util.concurrent.TimeUnit.SECONDS));
                return new byte[] {1, 2};
            });
            var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
            try {
                var captured = executor.submit(() -> com.mlr.module.iot.service.video.runtime.VideoRuntimeActor.run(92001L, () -> {
                    fixture.snapshots.captureAlarm(alarm);
                    return null;
                }));
                assertTrue(entered.await(10, java.util.concurrent.TimeUnit.SECONDS));
                String captureId = String.valueOf(VideoAlarmSnapshotMetadata.snapshot(fixture.alarms.selectById(alarm.getId())).get("captureId"));
                fixture.transaction.executeWithoutResult(status -> fixture.alarmService.handle(alarm.getId(), "抓图期间处置"));
                assertEquals(captureId, VideoAlarmSnapshotMetadata.snapshot(fixture.alarms.selectById(alarm.getId())).get("captureId"));
                release.countDown();
                captured.get(15, java.util.concurrent.TimeUnit.SECONDS);
                var completed = fixture.alarms.selectById(alarm.getId());
                assertEquals("SUCCESS", VideoAlarmSnapshotMetadata.snapshot(completed).get("status"));
                assertEquals("http://files/隔离测试.jpg", completed.getSnapshotUrl());
                fixture.transaction.executeWithoutResult(status -> fixture.alarmService.handle(alarm.getId(), null));
                assertEquals(completed.getSnapshotUrl(), fixture.alarms.selectById(alarm.getId()).getSnapshotUrl());
            } finally {
                release.countDown();
                executor.shutdownNow();
            }
        }
    }

    /** 上传响应迟到时告警已删除，不允许附图或复活。 */
    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "IOT_VIDEO_ALARM_ISOLATED_DB", matches = "1")
    void isolatedDatabaseDeletedAlarmIsNotRevivedByLateUpload() throws Exception {
        try (var fixture = new DatabaseFixture()) {
            var alarm = fixture.pendingAlarm();
            when(fixture.files.createFile(any(byte[].class), anyString())).thenAnswer(call -> {
                fixture.transaction.executeWithoutResult(status -> fixture.alarmService.delete(alarm.getId()));
                return "http://files/迟到测试.jpg";
            });
            fixture.snapshots.captureAlarm(alarm);
            org.junit.jupiter.api.Assertions.assertNull(fixture.alarms.selectById(alarm.getId()));
            assertEquals(1, fixture.jdbc.queryForObject("SELECT deleted FROM iot_video_alarm WHERE id=?", Integer.class, alarm.getId()));
            org.junit.jupiter.api.Assertions.assertNull(fixture.jdbc.queryForObject("SELECT snapshot_url FROM iot_video_alarm WHERE id=?", String.class, alarm.getId()));
        }
    }

    /** 只允许本轮显式启用、回环隧道下的固定临时库，不读取业务凭据。 */
    private static class DatabaseFixture implements AutoCloseable {
        final VideoAlarmMapper alarms;
        final org.springframework.jdbc.core.JdbcTemplate jdbc;
        final org.springframework.transaction.support.TransactionTemplate transaction;
        final VideoZlmClient media = mock(VideoZlmClient.class);
        final VideoSnapshotFiles files = mock(VideoSnapshotFiles.class);
        final com.mlr.module.iot.service.video.runtime.VideoEventPublisher events = mock(com.mlr.module.iot.service.video.runtime.VideoEventPublisher.class);
        final com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService platform = mock(com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService.class);
        final com.mlr.module.iot.service.video.alarm.VideoAlarmServiceImpl alarmService = new com.mlr.module.iot.service.video.alarm.VideoAlarmServiceImpl();
        final VideoSnapshotService snapshots;
        final org.springframework.security.core.context.SecurityContext previousSecurity = org.springframework.security.core.context.SecurityContextHolder.getContext();
        final Long previousTenant = com.mlr.framework.tenant.core.context.TenantContextHolder.getTenantId();

        DatabaseFixture() throws Exception {
            String url = System.getenv("IOT_VIDEO_TEST_JDBC_URL");
            if (url == null || !url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/iot_app_test"))
                throw new IllegalArgumentException("只允许本轮回环隧道专用临时 PostgreSQL");
            var datasource = new org.springframework.jdbc.datasource.DriverManagerDataSource(url, "video_alarm_test", "");
            datasource.setDriverClassName("org.postgresql.Driver");
            var factory = new com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean();
            factory.setDataSource(datasource);
            var configuration = new com.baomidou.mybatisplus.core.MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            factory.setConfiguration(configuration);
            var global = new com.baomidou.mybatisplus.core.config.GlobalConfig();
            global.setDbConfig(new com.baomidou.mybatisplus.core.config.GlobalConfig.DbConfig()
                    .setIdType(com.baomidou.mybatisplus.annotation.IdType.INPUT)
                    .setKeyGenerators(List.of(new com.baomidou.mybatisplus.extension.incrementer.PostgreKeyGenerator())));
            global.setMetaObjectHandler(new com.mlr.framework.mybatis.core.handler.DefaultDBFieldHandler());
            factory.setGlobalConfig(global);
            var interceptor = new com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor();
            interceptor.addInnerInterceptor(new com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor(
                    new com.mlr.framework.tenant.core.db.TenantDatabaseInterceptor(new com.mlr.framework.tenant.config.TenantProperties())));
            factory.setPlugins(interceptor);
            var sessions = factory.getObject();
            configuration.addMapper(VideoAlarmMapper.class);
            alarms = new org.mybatis.spring.SqlSessionTemplate(sessions).getMapper(VideoAlarmMapper.class);
            jdbc = new org.springframework.jdbc.core.JdbcTemplate(datasource);
            assertEquals("iot_app_test", jdbc.queryForObject("SELECT current_database()", String.class));
            assertEquals("video_alarm_test", jdbc.queryForObject("SELECT current_user", String.class));
            assertEquals("video-alarm-20261007", jdbc.queryForObject("SELECT task FROM video_alarm_test_marker", String.class));
            var transactions = new org.springframework.jdbc.datasource.DataSourceTransactionManager(datasource);
            transaction = new org.springframework.transaction.support.TransactionTemplate(transactions);
            var store = mock(VideoRuntimeStore.class);
            var channels = mock(VideoChannelMapper.class);
            var nodes = mock(VideoMediaServerService.class);
            var props = new VideoRuntimeProperties();
            props.setHookSecret("01234567890123456789012345678901");
            var operation = new VideoOperation();
            operation.setId("隔离数据库实时会话"); operation.setTenantId(92001L); operation.setChannelId(2L); operation.setDeviceId(11L);
            operation.setMediaServerId(3L); operation.setStream("隔离实时"); operation.setKind(VideoOperation.Kind.PREVIEW);
            operation.setState(VideoOperation.State.READY); operation.setDeadline(Long.MAX_VALUE);
            when(store.operations()).thenReturn(List.of(operation)); when(store.get(operation.getId())).thenReturn(operation);
            var channel = new VideoChannelDO().setId(2L).setDeviceId(11L); channel.setTenantId(92001L);
            when(channels.selectById(2L)).thenReturn(channel); when(nodes.getMediaServer(3L)).thenReturn(new VideoMediaServerDO());
            when(media.snapshot(any(), anyString(), anyString(), anyInt(), any())).thenReturn(new byte[] {1, 2});
            when(files.createFile(any(byte[].class), anyString())).thenReturn("http://files/隔离测试.jpg");
            snapshots = new VideoSnapshotService(store, channels, alarms, nodes, media, files, props);
            org.springframework.test.util.ReflectionTestUtils.setField(snapshots, "transactionManager", transactions);
            org.springframework.test.util.ReflectionTestUtils.setField(snapshots, "events", events);
            // 隔离库直接构造服务，显式装配当前租户策略及所属通道。
            var configs = mock(com.mlr.module.iot.service.video.alarm.VideoAlarmConfigService.class);
            var settings = new com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmSettingsRespVO();
            var enabled = new com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmConfigRespVO();
            enabled.setEnabled(true);
            enabled.setSnapshotEnabled(true);
            settings.setPlatform(enabled);
            settings.setTenant(enabled);
            when(configs.currentPolicy()).thenReturn(settings);
            org.springframework.test.util.ReflectionTestUtils.setField(alarmService, "configs", configs);
            org.springframework.test.util.ReflectionTestUtils.setField(alarmService, "channelMapper", channels);
            org.springframework.test.util.ReflectionTestUtils.setField(alarmService, "alarmMapper", alarms);
            org.springframework.test.util.ReflectionTestUtils.setField(alarmService, "snapshots", snapshots);
            org.springframework.test.util.ReflectionTestUtils.setField(alarmService, "platformRuntime", platform);
            org.springframework.test.util.ReflectionTestUtils.setField(alarmService, "events", events);
            org.springframework.test.util.ReflectionTestUtils.setField(alarmService, "snapshotExecutor", (java.util.concurrent.Executor) Runnable::run);
            org.springframework.test.util.ReflectionTestUtils.setField(alarmService, "notificationExecutor", (java.util.concurrent.Executor) Runnable::run);
            com.mlr.framework.tenant.core.context.TenantContextHolder.setTenantId(92001L);
            org.springframework.security.core.context.SecurityContextHolder.setContext(org.springframework.security.core.context.SecurityContextHolder.createEmptyContext());
            com.mlr.framework.security.core.util.SecurityFrameworkUtils.setLoginUser(
                    new com.mlr.framework.security.core.LoginUser().setId(1L).setUserType(2).setTenantId(92001L), new org.springframework.mock.web.MockHttpServletRequest());
        }

        com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO pendingAlarm() {
            var alarm = new com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO();
            alarm.setTenantId(92001L); alarm.setChannelId(2L); alarm.setDeviceId(11L);
            alarm.setAlarmTime(java.time.LocalDateTime.now()); alarm.setSource("DEVICE"); alarm.setHandled(false);
            alarm.setExtra(VideoAlarmSnapshotMetadata.pending(alarm, System.currentTimeMillis()));
            transaction.executeWithoutResult(status -> alarms.insert(alarm));
            return alarms.selectById(alarm.getId());
        }

        @Override public void close() {
            alarmService.shutdownExecutors();
            if (previousTenant == null) com.mlr.framework.tenant.core.context.TenantContextHolder.clear();
            else com.mlr.framework.tenant.core.context.TenantContextHolder.setTenantId(previousTenant);
            org.springframework.security.core.context.SecurityContextHolder.setContext(previousSecurity);
        }
    }

    private static class AlarmFixture {
        final VideoRuntimeProperties props = new VideoRuntimeProperties();
        final com.mlr.module.iot.service.video.camera.VideoCameraClient camera =
                mock(com.mlr.module.iot.service.video.camera.VideoCameraClient.class);
        final VideoRuntimeStore store = mock(VideoRuntimeStore.class);
        final VideoChannelMapper channels = mock(VideoChannelMapper.class);
        final VideoAlarmMapper alarms = mock(VideoAlarmMapper.class);
        final VideoMediaServerService nodes = mock(VideoMediaServerService.class);
        final VideoZlmClient media = mock(VideoZlmClient.class);
        final VideoSnapshotFiles files = mock(VideoSnapshotFiles.class);
        final com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO alarm =
                new com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO();
        final org.springframework.transaction.PlatformTransactionManager transactions = mock(org.springframework.transaction.PlatformTransactionManager.class);
        final VideoSnapshotService service;

        AlarmFixture() {
            props.setHookSecret("01234567890123456789012345678901");
            var channel = new VideoChannelDO().setId(2L);
            channel.setTenantId(1L);
            alarm.setId(7L);
            alarm.setChannelId(2L);
            alarm.setTenantId(1L);
            alarm.setExtra(java.util.Map.of("snapshot", java.util.Map.of(
                    "status", "PENDING", "receivedAt", System.currentTimeMillis())));
            when(store.get(anyString())).thenAnswer(call -> store.operations().stream()
                    .filter(operation -> operation.getId().equals(call.getArgument(0))).findFirst().orElse(null));
            when(channels.selectById(2L)).thenReturn(channel);
            when(alarms.selectById(7L)).thenReturn(alarm);
            when(alarms.selectSnapshotForUpdate(7L, 1L)).thenAnswer(call -> alarms.selectById(7L));
            org.mockito.Mockito.doAnswer(call -> {
                var update = (com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO) call.getArgument(0);
                alarm.setExtra(update.getExtra());
                alarm.setSnapshotUrl(update.getSnapshotUrl());
                return 1;
            }).when(alarms).updateById(any(com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO.class));
            when(nodes.getMediaServer(3L)).thenReturn(new VideoMediaServerDO());
            when(media.snapshot(any(), anyString(), anyString(), anyInt(), any())).thenReturn(new byte[] {1, 2});
            when(files.createFile(any(byte[].class), anyString())).thenReturn("http://files/现场.jpg");
            service = new VideoSnapshotService(store, channels, alarms, nodes, media, files, props);
            when(transactions.getTransaction(any())).thenAnswer(call -> new org.springframework.transaction.support.SimpleTransactionStatus());
            org.springframework.test.util.ReflectionTestUtils.setField(service, "transactionManager", transactions);
            org.springframework.test.util.ReflectionTestUtils.setField(service, "events", mock(com.mlr.module.iot.service.video.runtime.VideoEventPublisher.class));
            org.springframework.test.util.ReflectionTestUtils.setField(service, "camera", camera);
        }

        VideoRuntimeProperties.CameraConnection enableDeviceSnapshot() {
            props.setEnabled(true);
            var connection = new VideoRuntimeProperties.CameraConnection();
            connection.setTenantId(1L);
            connection.setSnapshotVerified(true);
            props.getCameraConnections().put(2L, connection);
            return connection;
        }

        VideoOperation operation(String stream, VideoOperation.Kind kind) {
            var operation = new VideoOperation();
            operation.setId(stream);
            operation.setKind(kind);
            operation.setState(VideoOperation.State.READY);
            operation.setTenantId(1L);
            operation.setChannelId(2L);
            operation.setDeviceId(11L);
            operation.setMediaServerId(3L);
            operation.setStream(stream);
            operation.setDeadline(Long.MAX_VALUE);
            return operation;
        }
    }

}
