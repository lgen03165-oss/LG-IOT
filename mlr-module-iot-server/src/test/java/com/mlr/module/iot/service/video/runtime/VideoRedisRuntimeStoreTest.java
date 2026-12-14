package com.mlr.module.iot.service.video.runtime;

import com.mlr.framework.common.util.json.JsonUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.Redisson;
import org.redisson.config.Config;
import org.redisson.api.RMap;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 到期索引对账不能重新保存业务状态或延后已有清理任务。 */
class VideoRedisRuntimeStoreTest {
    @Test
    void reconciliationOnlyRepairsMissingIndexWithoutRewritingOperation() {
        var redis = mock(RedissonClient.class);
        RMap<String, String> data = mock(RMap.class);
        var script = mock(RScript.class);
        when(redis.<String, String>getMap("iot:video:runtime:operations", StringCodec.INSTANCE))
                .thenReturn(data);
        when(redis.getScript(StringCodec.INSTANCE)).thenReturn(script);
        when(redis.getLock(anyString())).thenReturn(mock(org.redisson.api.RLock.class));
        var op = new VideoOperation();
        op.setId("cleanup");
        op.setState(VideoOperation.State.STOPPING);
        op.setCleanupRequired(true);
        when(data.keySet()).thenReturn(Set.of(op.getId()));
        when(data.get(op.getId())).thenReturn(JsonUtils.toJsonString(op));

        new VideoRedisRuntimeStore(redis).reconcileSchedule(128);

        verify(script).eval(eq(RScript.Mode.READ_WRITE),
                argThat((String lua) -> lua.contains("'NX'") && !lua.contains("'hset'")),
                eq(RScript.ReturnType.LONG), anyList(), eq(op.getId()), eq("0"));
    }

    private static final String PREFIX = "iot:video:runtime:";

    private RedissonClient isolatedClient(String namespace) {
        var config = new Config();
        config.useSingleServer().setAddress(System.getenv("IOT_VIEWER_TEST_REDIS_URL"))
                .setNameMapper(new org.redisson.config.NameMapper() {
                    public String map(String name) { return namespace + name; }
                    public String unmap(String name) {
                        return name.startsWith(namespace) ? name.substring(namespace.length()) : name;
                    }
                });
        return Redisson.create(config);
    }

    private VideoOperation parent(VideoRuntimeStore store, String id) {
        var op = new VideoOperation();
        op.setId(id);
        op.setStream("source-" + id);
        op.setState(VideoOperation.State.READY);
        op.setDeadline(Long.MAX_VALUE);
        store.save(op);
        store.claimStream(op.getStream(), id);
        return op;
    }

    private VideoTranscode transcode(String generation, String stream) {
        var transcode = new VideoTranscode();
        transcode.setGeneration(generation);
        transcode.setStream(stream);
        transcode.setNextCheckAt(123456);
        transcode.setState(VideoOperation.State.STARTING);
        transcode.setCreationPending(true);
        return transcode;
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "IOT_VIEWER_TEST_REDIS_URL", matches = "redis://127\\.0\\.0\\.1:16386")
    void transcodeClaimPersistsParentAliasAndScheduleAndReleaseKeepsSource() {
        var client = isolatedClient("mlr-transcode-store-" + UUID.randomUUID() + ":");
        try {
            var store = new VideoRedisRuntimeStore(client);
            var op = parent(store, "parent");
            op.setTranscode(transcode("generation", "derived"));
            assertFalse(store.locked(op.getId(), () -> store.saveAndClaimTranscode(op, 1)));
            assertNull(store.get(op.getId()).getTranscode());
            assertNull(store.streamOwner("derived"));
            assertTrue(store.locked(op.getId(), () -> store.saveAndClaimTranscode(op, 2)));
            assertEquals(2, store.resourceOperations());
            assertEquals("parent", store.streamOwner("derived"));
            assertEquals("generation", store.get(op.getId()).getTranscode().getGeneration());
            assertEquals(Double.valueOf(123456D), client.getScoredSortedSet(PREFIX + "due:v1", StringCodec.INSTANCE).getScore("parent"));
            // 已占用的资源续存不因管理员降低额度而丢失。
            assertTrue(store.locked(op.getId(), () -> store.saveAndClaimTranscode(op, 1)));
            var other = parent(store, "other");
            store.releaseStream("derived", "parent");
            store.claimStream("derived", other.getId());
            op.setTranscode(null);
            store.locked(op.getId(), () -> { store.saveAndReleaseTranscode(op, "derived"); return null; });
            assertNull(store.get(op.getId()).getTranscode());
            assertEquals("other", store.streamOwner("derived"));
            assertEquals("parent", store.streamOwner(op.getStream()));
            assertEquals(Double.valueOf(Long.MAX_VALUE * 1D), client.getScoredSortedSet(PREFIX + "due:v1", StringCodec.INSTANCE).getScore("parent"));
        } finally {
            client.getKeys().deleteByPattern("*");
            client.shutdown();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "IOT_VIEWER_TEST_REDIS_URL", matches = "redis://127\\.0\\.0\\.1:16386")
    void concurrentTranscodesCannotExceedSharedResourceQuota() throws Exception {
        String namespace = "mlr-transcode-store-" + UUID.randomUUID() + ":";
        var first = isolatedClient(namespace);
        var second = isolatedClient(namespace);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var a = new VideoRedisRuntimeStore(first);
            var b = new VideoRedisRuntimeStore(second);
            var parentA = parent(a, "a");
            var parentB = parent(b, "b");
            parentA.setTranscode(transcode("a-generation", "a-derived"));
            parentB.setTranscode(transcode("b-generation", "b-derived"));
            var start = new CountDownLatch(1);
            var claimA = workers.submit(() -> { start.await(); return a.locked("a", () -> a.saveAndClaimTranscode(parentA, 3)); });
            var claimB = workers.submit(() -> { start.await(); return b.locked("b", () -> b.saveAndClaimTranscode(parentB, 3)); });
            start.countDown();
            assertNotEquals(claimA.get(10, TimeUnit.SECONDS), claimB.get(10, TimeUnit.SECONDS));
            assertEquals(3, a.resourceOperations());
            assertEquals(1, a.operations().stream().filter(op -> op.getTranscode() != null).count());
        } finally {
            workers.shutdownNow();
            first.getKeys().deleteByPattern("*");
            second.shutdown();
            first.shutdown();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "IOT_VIEWER_TEST_REDIS_URL", matches = "redis://127\\.0\\.0\\.1:16386")
    void conflictingOwnerCorruptParentAndStaleGenerationDoNotMutateRedis() {
        var client = isolatedClient("mlr-transcode-store-" + UUID.randomUUID() + ":");
        try {
            var store = new VideoRedisRuntimeStore(client);
            var op = parent(store, "parent");
            op.setTranscode(transcode("generation", "derived"));
            store.claimStream("derived", "other");
            assertFalse(store.saveAndClaimTranscode(op, 10));
            assertNull(store.get("parent").getTranscode());
            store.releaseStream("derived", "other");
            var data = client.<String, String>getMap(PREFIX + "operations", StringCodec.INSTANCE);
            data.put("parent", "invalid-json");
            assertFalse(store.saveAndClaimTranscode(op, 10));
            assertEquals("invalid-json", data.get("parent"));
            assertNull(store.streamOwner("derived"));
            store.save(op);
            assertTrue(store.saveAndClaimTranscode(op, 10));
            var stale = store.get("parent");
            stale.setTranscode(transcode("old-generation", "old-derived"));
            assertFalse(store.saveAndClaimTranscode(stale, 10));
            stale.setTranscode(null);
            store.saveAndReleaseTranscode(stale, "old-derived");
            assertEquals("generation", store.get("parent").getTranscode().getGeneration());
            assertEquals("parent", store.streamOwner("derived"));
            store.releaseStream(op.getStream(), "parent");
            assertFalse(store.saveAndClaimTranscode(op, 10));
        } finally {
            client.getKeys().deleteByPattern("*");
            client.shutdown();
        }
    }

    /** 内存回归只验证默认接口互斥，不作为真实 Redis 的运行证据。 */
    private VideoRuntimeStore memoryStore() {
        var store = mock(VideoRuntimeStore.class, CALLS_REAL_METHODS);
        var data = new java.util.concurrent.ConcurrentHashMap<String, String>();
        var streams = new java.util.concurrent.ConcurrentHashMap<String, String>();
        when(store.get(anyString())).thenAnswer(call -> JsonUtils.parseObject(data.get(call.getArgument(0)), VideoOperation.class));
        doAnswer(call -> {
            VideoOperation op = call.getArgument(0);
            data.put(op.getId(), JsonUtils.toJsonString(op));
            return null;
        }).when(store).save(any());
        when(store.operations()).thenAnswer(call -> data.values().stream()
                .map(json -> JsonUtils.parseObject(json, VideoOperation.class)).toList());
        when(store.streamOwner(anyString())).thenAnswer(call -> streams.get(call.getArgument(0)));
        when(store.claimStream(anyString(), anyString())).thenAnswer(call -> {
            String stream = call.getArgument(0);
            String id = call.getArgument(1);
            String owner = streams.putIfAbsent(stream, id);
            return owner == null ? id : owner;
        });
        return store;
    }

    private void assertCleanedHistoryReleasesQuota(VideoRuntimeStore store) {
        var stopped = parent(store, "stopped");
        stopped.setState(VideoOperation.State.STOPPED);
        stopped.setCleanupRequired(true);
        stopped.setRetainUntil(Long.MAX_VALUE);
        store.save(stopped);

        var candidate = new VideoOperation();
        candidate.setId("candidate");
        candidate.setStream("source-candidate");
        candidate.setState(VideoOperation.State.READY);
        candidate.setDeadline(Long.MAX_VALUE);

        assertFalse(store.saveAndAdmitOperation(candidate, 1));
        stopped.setCleanupRequired(false);
        store.save(stopped);
        assertTrue(store.saveAndAdmitOperation(candidate, 1));
        assertEquals(1, store.resourceOperations());
        assertNotNull(store.get(stopped.getId()));

        store.claimStream(candidate.getStream(), candidate.getId());
        candidate.setTranscode(transcode("generation", "derived"));
        assertTrue(store.saveAndClaimTranscode(candidate, 2));
        assertEquals(2, store.resourceOperations());
    }

    @Test
    void memoryQuotaExcludesCleanedHistory() {
        assertCleanedHistoryReleasesQuota(memoryStore());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "IOT_VIEWER_TEST_REDIS_URL", matches = "redis://127\\.0\\.0\\.1:16386")
    void redisQuotaExcludesCleanedHistory() {
        var client = isolatedClient("mlr-video-quota-" + UUID.randomUUID() + ":");
        try {
            assertCleanedHistoryReleasesQuota(new VideoRedisRuntimeStore(client));
        } finally {
            client.getKeys().deleteByPattern("*");
            client.shutdown();
        }
    }

    private void competeParentAndTranscode(VideoRuntimeStore a, VideoRuntimeStore b) throws Exception {
        var existing = parent(a, "existing");
        existing.setTranscode(transcode("generation", "derived"));
        var candidate = new VideoOperation();
        candidate.setId("candidate");
        candidate.setState(VideoOperation.State.READY);
        candidate.setDeadline(Long.MAX_VALUE);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var start = new CountDownLatch(1);
            var parentClaim = workers.submit(() -> {
                start.await();
                return a.saveAndAdmitOperation(candidate, 2);
            });
            var childClaim = workers.submit(() -> {
                start.await();
                return b.saveAndClaimTranscode(existing, 2);
            });
            start.countDown();
            assertNotEquals(parentClaim.get(10, TimeUnit.SECONDS), childClaim.get(10, TimeUnit.SECONDS));
            assertEquals(2, a.resourceOperations());
            assertEquals(a.get("candidate") == null, a.get("existing").getTranscode() != null);
            // 已存操作幂等重试不能覆盖最新状态，也不因额度下调而失败。
            var duplicate = new VideoOperation();
            duplicate.setId("existing");
            duplicate.setState(VideoOperation.State.FAILED);
            assertTrue(a.saveAndAdmitOperation(duplicate, 1));
            assertEquals(VideoOperation.State.READY, a.get("existing").getState());
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void memoryParentAndTranscodeAdmissionsShareAtomicQuota() throws Exception {
        var store = memoryStore();
        competeParentAndTranscode(store, store);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "IOT_VIEWER_TEST_REDIS_URL", matches = "redis://127\\.0\\.0\\.1:16386")
    void redisParentAndTranscodeAdmissionsShareAtomicQuota() throws Exception {
        String namespace = "mlr-transcode-store-" + UUID.randomUUID() + ":";
        var first = isolatedClient(namespace);
        var second = isolatedClient(namespace);
        try {
            competeParentAndTranscode(new VideoRedisRuntimeStore(first), new VideoRedisRuntimeStore(second));
        } finally {
            first.getKeys().deleteByPattern("*");
            second.shutdown();
            first.shutdown();
        }
    }
}
