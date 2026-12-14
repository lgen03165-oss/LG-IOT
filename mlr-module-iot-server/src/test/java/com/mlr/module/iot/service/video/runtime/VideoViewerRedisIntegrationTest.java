package com.mlr.module.iot.service.video.runtime;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.core.messagebus.core.IotMessageBus;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.device.VideoDeviceService;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 只连接隔离 Redis 测试端口，验证真实序列化、跨实例取流互斥和租约退出。 */
@EnabledIfEnvironmentVariable(named = "IOT_VIEWER_TEST_REDIS_URL", matches = "redis://127\\.0\\.0\\.1:16386")
class VideoViewerRedisIntegrationTest {
    private RedissonClient client() {
        var config = new Config();
        config.useSingleServer().setAddress(System.getenv("IOT_VIEWER_TEST_REDIS_URL"))
                .setNameMapper(new org.redisson.config.NameMapper() {
                    private final String prefix = "mlr-video-viewer-regression-20261007:";
                    public String map(String name) { return prefix + name; }
                    public String unmap(String name) { return name.startsWith(prefix) ? name.substring(prefix.length()) : name; }
                });
        return Redisson.create(config);
    }

    private VideoRuntimeService service(VideoRuntimeStore store) {
        var props = new VideoRuntimeProperties();
        props.setEnabled(true);
        props.setHookBaseUrl("http://127.0.0.1:48191");
        props.setGatewaySecret("01234567890123456789012345678901");
        props.setHookSecret("01234567890123456789012345678901");
        var devices = mock(VideoDeviceService.class);
        var channels = mock(VideoChannelService.class);
        var nodes = mock(VideoMediaServerService.class);
        var device = new VideoDeviceDO().setId(2L).setGbDeviceId("34020000001110000001")
                .setMediaServerId(4L).setStreamMode("UDP");
        device.setTenantId(1L);
        var channel = new VideoChannelDO().setId(3L).setDeviceId(2L).setSourceType("GB28181")
                .setChannelType("CHANNEL").setSourceChannelId("34020000001320000001");
        channel.setTenantId(1L);
        var node = new VideoMediaServerDO().setId(4L).setEnabled(true).setRtpEnabled(true)
                .setApiHost("127.0.0.1").setSdpHost("127.0.0.1").setStreamHost("127.0.0.1").setHttpPort(8080);
        when(devices.getDevice(2L)).thenReturn(device);
        when(channels.getChannel(3L)).thenReturn(channel);
        when(nodes.chooseMediaServer(4L)).thenReturn(node);
        when(nodes.getMediaServer(4L)).thenReturn(node);
        var media = mock(VideoZlmClient.class);
        when(media.open(any(), anyString(), anyString(), anyString())).thenReturn(30000);
        // 夹具置为就绪后，新观看请求仍须查到媒体流，不能只依赖缓存状态。
        when(media.sourceAbsent(any(), eq("rtp"), anyString())).thenReturn(false);
        return new VideoRuntimeService(props, store, devices, channels, nodes, mock(IotMessageBus.class), media,
                mock(com.mlr.module.iot.service.video.record.VideoRecordService.class),
                mock(com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper.class),
                mock(com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper.class));
    }

    @Test
    void concurrentInstancesShareGenerationAndSurvivingInstanceHonorsReleasedAndExpiredLeases() throws Exception {
        var firstClient = client();
        var secondClient = client();
        var workers = Executors.newFixedThreadPool(2);
        try {
            // 防止配置错误把测试写到已有业务 Redis；实例由外部验证流程创建并销毁。
            assertEquals(0, firstClient.getKeys().count(), "必须使用空的专用测试实例");
            var firstStore = new VideoRedisRuntimeStore(firstClient);
            var secondStore = new VideoRedisRuntimeStore(secondClient);
            firstStore.bind(new VideoRuntimeStore.Binding(2L, 1L, "gateway", System.currentTimeMillis() + 60000,
                    "registration", "UDP", "127.0.0.1", 5060));
            var first = service(firstStore);
            var second = service(secondStore);
            var start = new CountDownLatch(1);
            var a = workers.submit(() -> {
                TenantContextHolder.setTenantId(1L);
                try {
                    start.await();
                    return first.acquireViewer(3L, "page-a", "request-a", 10L);
                } finally { TenantContextHolder.clear(); }
            });
            var b = workers.submit(() -> {
                TenantContextHolder.setTenantId(1L);
                try {
                    start.await();
                    return second.acquireViewer(3L, "page-b", "request-b", 11L);
                } finally { TenantContextHolder.clear(); }
            });
            start.countDown();
            var viewerA = a.get(20, TimeUnit.SECONDS);
            var viewerB = b.get(20, TimeUnit.SECONDS);
            assertEquals(viewerA.getSessionId(), viewerB.getSessionId());
            assertNotEquals(viewerA.getLeaseId(), viewerB.getLeaseId());
            assertEquals(1, secondStore.operations().size());
            assertEquals(2, secondStore.get(viewerA.getSessionId()).getViewers().size());
            long clock = System.currentTimeMillis();
            assertTrue(secondStore.dueOperations(clock, 128).isEmpty());
            assertEquals(1, secondStore.dueOperations(clock + 60000, 128).size());
            TenantContextHolder.setTenantId(1L);
            firstStore.locked(viewerA.getSessionId(), () -> {
                var op = firstStore.get(viewerA.getSessionId());
                op.setState(VideoOperation.State.READY);
                op.setDeadline(Long.MAX_VALUE);
                firstStore.save(op);
                return null;
            });
            first.manualRecording(viewerA.getSessionId(), true);
            first.releaseViewer(viewerA.getLeaseId(), 10L);
            firstClient.shutdown();
            var restartedClient = client();
            try {
                var restartedStore = new VideoRedisRuntimeStore(restartedClient);
                assertTrue(restartedStore.get(viewerA.getSessionId()).isManualRecording());
                assertEquals("RELEASED", restartedStore.get(viewerA.getSessionId()).getViewers().get(viewerA.getLeaseId()).getState());
            } finally { restartedClient.shutdown(); }
            assertTrue(secondStore.get(viewerA.getSessionId()).isManualRecording());
            assertFalse(second.noneReaderHook("01234567890123456789012345678901", 4L, "rtp",
                    secondStore.get(viewerA.getSessionId()).getStream()));
            assertEquals("ACTIVE", second.viewerSession(viewerB.getLeaseId(), 11L).getState());
            assertEquals("RELEASED", second.acquireViewer(3L, "page-a", "request-a", 10L).getState());
            var replacement = second.acquireViewer(3L, "page-a", "request-new", 10L);
            assertEquals("ACTIVE", replacement.getState());
            assertNotEquals(viewerA.getLeaseId(), replacement.getLeaseId());
            second.releaseViewer(viewerA.getLeaseId(), 10L);
            assertEquals("ACTIVE", second.viewerSession(replacement.getLeaseId(), 10L).getState());
            secondStore.locked(viewerB.getSessionId(), () -> {
                var op = secondStore.get(viewerB.getSessionId());
                op.getViewers().get(viewerB.getLeaseId()).setExpiresAt(0);
                secondStore.save(op);
                return null;
            });
            assertEquals("EXPIRED", second.renewViewers(List.of(viewerB.getLeaseId()), 11L).get(0).getState());
            assertEquals("EXPIRED", second.acquireViewer(3L, "page-b", "request-b", 11L).getState());
            // 用真实持久状态验证租约到期移动索引，旧版本缺索引可分批修复。
            secondStore.locked(viewerB.getSessionId(), () -> {
                var op = secondStore.get(viewerB.getSessionId());
                op.setDeadline(Long.MAX_VALUE);
                op.setViewerIdleUntil(System.currentTimeMillis() + 15000);
                secondStore.save(op);
                return null;
            });
            assertTrue(secondStore.dueOperations(System.currentTimeMillis(), 128).isEmpty());
            var dueIndex = secondClient.<String>getScoredSortedSet("iot:video:runtime:due:v1",
                    org.redisson.client.codec.StringCodec.INSTANCE);
            dueIndex.remove(viewerB.getSessionId());
            secondStore.reconcileSchedule(128);
            assertEquals(1, secondStore.dueOperations(System.currentTimeMillis() + 16000, 128).size());
            secondStore.remove(viewerB.getSessionId());
            assertNull(secondStore.get(viewerB.getSessionId()));
            assertFalse(dueIndex.contains(viewerB.getSessionId()));
            // 对账保留已有清理时间，缺失索引才补入；不重写持久状态。
            var cleanup = new VideoOperation();
            cleanup.setId("cleanup-index");
            cleanup.setState(VideoOperation.State.STOPPING);
            cleanup.setCleanupRequired(true);
            secondStore.save(cleanup);
            dueIndex.add(1, cleanup.getId());
            new VideoRedisRuntimeStore(secondClient).reconcileSchedule(128);
            assertEquals(1.0, dueIndex.getScore(cleanup.getId()));
            dueIndex.remove(cleanup.getId());
            new VideoRedisRuntimeStore(secondClient).reconcileSchedule(128);
            assertEquals(0.0, dueIndex.getScore(cleanup.getId()));
            secondStore.remove(cleanup.getId());
        } finally {
            TenantContextHolder.clear();
            workers.shutdownNow();
            if (!firstClient.isShutdown()) firstClient.shutdown();
            // 精确删除本测试命名空间的四个对象，不清空数据库或其它来源命名空间。
            secondClient.getMap("iot:video:runtime:streams", org.redisson.client.codec.StringCodec.INSTANCE).delete();
            secondClient.getMap("iot:video:runtime:bindings", org.redisson.client.codec.StringCodec.INSTANCE).delete();
            secondClient.getMap("iot:video:runtime:operations", org.redisson.client.codec.StringCodec.INSTANCE).delete();
            secondClient.getScoredSortedSet("iot:video:runtime:due:v1", org.redisson.client.codec.StringCodec.INSTANCE).delete();
            secondClient.shutdown();
        }
    }

}
