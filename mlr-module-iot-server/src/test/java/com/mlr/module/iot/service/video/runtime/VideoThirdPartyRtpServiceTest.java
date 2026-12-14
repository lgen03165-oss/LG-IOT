package com.mlr.module.iot.service.video.runtime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;

import org.junit.jupiter.api.*;

import java.util.*;
import java.util.function.Supplier;

/**
 * 第三方收流回归。
 *
 * <p>盯住一件事：开了收流端口就必须登记流占用。媒体节点的到流回调只带 app 与流名，
 * 平台靠流名反查会话；不登记的话流到了也认不出是谁的，会话一直停在启动中，
 * 最后按超时收掉——而调用方早就拿到了端口和播放地址，以为链路是通的。
 */
class VideoThirdPartyRtpServiceTest {

    /** 内存版运行登记，流占用行为与 Redis 实现一致。 */
    static class Store implements VideoRuntimeStore {
        final Map<String, VideoOperation> data = new LinkedHashMap<>();
        final Map<String, String> streams = new LinkedHashMap<>();

        public String claimStream(String streamName, String operationId) {
            String owner = streams.putIfAbsent(streamName, operationId);
            return owner == null ? operationId : owner;
        }

        public String streamOwner(String streamName) {
            return streams.get(streamName);
        }

        public void releaseStream(String streamName, String operationId) {
            streams.remove(streamName, operationId);
        }

        public VideoOperation get(String id) {
            return data.get(id);
        }

        public void save(VideoOperation op) {
            data.put(op.getId(), op);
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

    Store store;
    VideoZlmClient media;
    VideoRuntimeService runtime;
    VideoMediaServerDO node;
    VideoThirdPartyRtpService service;

    @BeforeEach
    void setup() {
        TenantContextHolder.setTenantId(1L);
        store = new Store();
        VideoRuntimeProperties props = new VideoRuntimeProperties();
        props.setEnabled(true);
        media = mock(VideoZlmClient.class);
        runtime = mock(VideoRuntimeService.class);
        VideoMediaServerService nodes = mock(VideoMediaServerService.class);
        node =
                new VideoMediaServerDO()
                        .setId(4L)
                        .setEnabled(true)
                        .setRtpEnabled(true)
                        .setSdpHost("10.0.0.2")
                        .setStreamHost("10.0.0.2");
        when(nodes.chooseMediaServer(4L)).thenReturn(node);
        when(runtime.playUrls(eq(node), eq("rtp"), anyString())).thenReturn(Map.of());
        service = new VideoThirdPartyRtpService(props, store, nodes, media, runtime);
    }

    @AfterEach
    void clear() {
        TenantContextHolder.clear();
    }

    /** 开收流端口时必须同时登记流占用，媒体回调才找得到这路会话。 */
    @Test
    void openReceiveClaimsStreamSoMediaCallbackCanLocateSession() {
        when(media.open(eq(node), anyString(), eq("1020304050"), eq("UDP"))).thenReturn(30000);

        Map<String, Object> result = service.openReceive(4L, "1020304050", "UDP");

        String stream = (String) result.get("stream");
        assertEquals(result.get("id"), store.streamOwner(stream));
        assertEquals(30000, result.get("port"));
    }

    /** 媒体节点开不出端口时要把流名还回去，不留下占着名字的空会话。 */
    @Test
    void failedOpenReleasesStreamClaim() {
        when(media.open(eq(node), anyString(), anyString(), eq("UDP")))
                .thenThrow(new IllegalStateException("媒体节点不可用"));

        assertThrows(IllegalStateException.class, () -> service.openReceive(4L, null, "UDP"));

        assertTrue(store.streams.isEmpty(), "流名占用没有回滚：" + store.streams);
        assertTrue(store.data.isEmpty());
    }

    /** 流传输模式只认国标支持的三种，其他一律拒绝。 */
    @Test
    void unknownStreamModeIsRejected() {
        assertThrows(RuntimeException.class, () -> service.openReceive(4L, null, "SRT"));
        verifyNoInteractions(media);
    }
}
