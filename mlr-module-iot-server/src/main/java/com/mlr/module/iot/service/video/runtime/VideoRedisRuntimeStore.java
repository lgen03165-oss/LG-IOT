package com.mlr.module.iot.service.video.runtime;

import com.mlr.framework.common.util.json.JsonUtils;

import lombok.RequiredArgsConstructor;

import org.redisson.api.RLock;
import org.redisson.api.RMap;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Supplier;

/** 复用平台Redisson；保留未完成清理的状态，重启后调度器继续释放资源。 */
@Component
@RequiredArgsConstructor
public class VideoRedisRuntimeStore implements VideoRuntimeStore {
    private static final String PREFIX = "iot:video:runtime:";
    private static final String RESOURCE_UNITS = """
            local function resourceUnits(operation)
                if operation.transcode and operation.transcode ~= cjson.null then return 2 end
                local state = operation.state
                local terminal = state == 'FAILED' or state == 'STOPPED' or state == 'SUCCEEDED'
                if terminal and operation.cleanupRequired ~= true then return 0 end
                return 1
            end
            """;
    private final RedissonClient redis;
    /** 对账游标只控制扫描进度，业务状态与到期索引始终保存在 Redis。 */
    private Iterator<String> reconcileCursor;
    /** 首轮连续分批初始化，完成后才进入低频对账。 */
    private long nextReconcileAt;

    private RMap<String, String> data() {
        return redis.getMap(PREFIX + "operations", StringCodec.INSTANCE);
    }

    private RMap<String, String> bindingMap() {
        return redis.getMap(PREFIX + "bindings", StringCodec.INSTANCE);
    }

    public VideoOperation get(String id) {
        return JsonUtils.parseObject(data().get(id), VideoOperation.class);
    }

    public void save(VideoOperation op) {
        long due = scheduledAt(op);
        redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE,
                "redis.call('hset',KEYS[1],ARGV[1],ARGV[2]); "
                        + "redis.call('zadd',KEYS[2],ARGV[3],ARGV[1]); return 1",
                RScript.ReturnType.LONG, List.of(PREFIX + "operations", PREFIX + "due:v1"),
                op.getId(), JsonUtils.toJsonString(op), String.valueOf(due));
    }

    /** 清理重试限频，但不能推迟更早的派生资源检查。 */
    private long scheduledAt(VideoOperation op) {
        long due = op.nextSweepAt();
        if (op.isCleanupRequired() && (op.terminal() || op.getState() == VideoOperation.State.STOPPING)) {
            due = System.currentTimeMillis() + 1000;
            if (op.getTranscode() != null && op.getTranscode().getNextCheckAt() > 0)
                due = Math.min(due, op.getTranscode().getNextCheckAt());
        }
        return due;
    }

    public boolean saveAndAdmitOperation(VideoOperation op, int maxOperations) {
        Number result = redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE, RESOURCE_UNITS + """
                if redis.call('hexists',KEYS[1],ARGV[1]) == 1 then return 1 end
                local resources = tonumber(ARGV[5])
                local entries = redis.call('hgetall',KEYS[1])
                for i=1,#entries,2 do
                    local valid,other = pcall(cjson.decode,entries[i+1])
                    if not valid or type(other) ~= 'table' then return 0 end
                    resources = resources + resourceUnits(other)
                end
                if resources > tonumber(ARGV[4]) then return 0 end
                redis.call('hset',KEYS[1],ARGV[1],ARGV[2])
                redis.call('zadd',KEYS[2],ARGV[3],ARGV[1])
                return 1
                """, RScript.ReturnType.LONG, List.of(PREFIX + "operations", PREFIX + "due:v1"),
                op.getId(), JsonUtils.toJsonString(op), String.valueOf(scheduledAt(op)),
                String.valueOf(maxOperations), String.valueOf(op.resourceUnits()));
        return result != null && result.longValue() == 1;
    }

    public boolean saveAndClaimTranscode(VideoOperation op, int maxOperations) {
        var transcode = op.getTranscode();
        if (transcode == null || transcode.getStream() == null || transcode.getGeneration() == null || op.getStream() == null
                || Objects.equals(transcode.getStream(), op.getStream())) return false;
        Number result = redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE, RESOURCE_UNITS + """
                local raw = redis.call('hget',KEYS[1],ARGV[1])
                if not raw or redis.call('hget',KEYS[3],ARGV[4]) ~= ARGV[1] then return 0 end
                local ok,current = pcall(cjson.decode,raw)
                if not ok or type(current) ~= 'table' or current.stream ~= ARGV[4] then return 0 end
                local previous = current.transcode
                if previous and previous ~= cjson.null then
                    if previous.generation ~= ARGV[6] or previous.stream ~= ARGV[5] then return 0 end
                end
                local owner = redis.call('hget',KEYS[3],ARGV[5])
                if owner and owner ~= ARGV[1] then return 0 end
                if not owner then
                    local resources = 2
                    local entries = redis.call('hgetall',KEYS[1])
                    for i=1,#entries,2 do
                        if entries[i] ~= ARGV[1] then
                            local valid,other = pcall(cjson.decode,entries[i+1])
                            if not valid or type(other) ~= 'table' then return 0 end
                            resources = resources + resourceUnits(other)
                        end
                    end
                    if resources > tonumber(ARGV[7]) then return 0 end
                end
                redis.call('hset',KEYS[1],ARGV[1],ARGV[2])
                redis.call('hset',KEYS[3],ARGV[5],ARGV[1])
                redis.call('zadd',KEYS[2],ARGV[3],ARGV[1])
                return 1
                """, RScript.ReturnType.LONG,
                List.of(PREFIX + "operations", PREFIX + "due:v1", PREFIX + "streams"),
                op.getId(), JsonUtils.toJsonString(op), String.valueOf(scheduledAt(op)), op.getStream(),
                transcode.getStream(), transcode.getGeneration(), String.valueOf(maxOperations));
        return result != null && result.longValue() == 1;
    }

    public void saveAndReleaseTranscode(VideoOperation op, String stream) {
        if (op.getTranscode() != null || stream == null || Objects.equals(stream, op.getStream())) return;
        redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE, """
                local raw = redis.call('hget',KEYS[1],ARGV[1])
                if not raw then return 0 end
                local ok,current = pcall(cjson.decode,raw)
                if not ok or type(current) ~= 'table' or current.stream == ARGV[4] then return 0 end
                local previous = current.transcode
                if previous and previous ~= cjson.null and previous.stream ~= ARGV[4] then return 0 end
                redis.call('hset',KEYS[1],ARGV[1],ARGV[2])
                redis.call('zadd',KEYS[2],ARGV[3],ARGV[1])
                if redis.call('hget',KEYS[3],ARGV[4]) == ARGV[1] then
                    redis.call('hdel',KEYS[3],ARGV[4])
                end
                return 1
                """, RScript.ReturnType.LONG,
                List.of(PREFIX + "operations", PREFIX + "due:v1", PREFIX + "streams"),
                op.getId(), JsonUtils.toJsonString(op), String.valueOf(scheduledAt(op)), stream);
    }

    @Override
    public void saveAndReleaseStream(VideoOperation op) {
        redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE, """
                redis.call('hset',KEYS[1],ARGV[1],ARGV[2])
                redis.call('zadd',KEYS[2],ARGV[3],ARGV[1])
                if redis.call('hget',KEYS[3],ARGV[4]) == ARGV[1] then
                    redis.call('hdel',KEYS[3],ARGV[4])
                end
                return 1
                """, RScript.ReturnType.LONG,
                List.of(PREFIX + "operations", PREFIX + "due:v1", PREFIX + "streams"),
                op.getId(), JsonUtils.toJsonString(op), String.valueOf(scheduledAt(op)), op.getStream());
    }

    public void remove(String id) {
        redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE,
                "redis.call('hdel',KEYS[1],ARGV[1]); redis.call('zrem',KEYS[2],ARGV[1]); return 1",
                RScript.ReturnType.LONG, List.of(PREFIX + "operations", PREFIX + "due:v1"), id);
    }

    public Collection<VideoOperation> dueOperations(long now, int limit) {
        Collection<String> ids = redis.<String>getScoredSortedSet(PREFIX + "due:v1", StringCodec.INSTANCE)
                .valueRange(Double.NEGATIVE_INFINITY, true, now, true, 0, limit);
        if (ids.isEmpty()) return List.of();
        return data().getAll(new HashSet<>(ids)).values().stream()
                .map(json -> JsonUtils.parseObject(json, VideoOperation.class)).toList();
    }

    public synchronized void reconcileSchedule(int limit) {
        if (System.currentTimeMillis() < nextReconcileAt) return;
        if (reconcileCursor == null || !reconcileCursor.hasNext()) reconcileCursor = data().keySet().iterator();
        for (int count = 0; count < limit && reconcileCursor.hasNext(); count++) {
            String id = reconcileCursor.next();
            locked(id, () -> {
                var current = get(id);
                // 正常保存已原子更新索引；对账只补缺项，不能延后清理重试或重写业务状态。
                if (current != null) redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE,
                        "return redis.call('zadd',KEYS[1],'NX',ARGV[2],ARGV[1])",
                        RScript.ReturnType.LONG, List.of(PREFIX + "due:v1"),
                        id, String.valueOf(current.nextSweepAt()));
                return null;
            });
        }
        if (!reconcileCursor.hasNext()) {
            reconcileCursor = null;
            nextReconcileAt = System.currentTimeMillis() + 60000;
        }
    }

    public Collection<VideoOperation> operations() {
        return data().readAllValues().stream()
                .map(s -> JsonUtils.parseObject(s, VideoOperation.class))
                .toList();
    }

    public <T> T locked(String id, Supplier<T> action) {
        RLock lock = redis.getLock(PREFIX + "lock:" + id);
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    private RMap<String, String> streamMap() {
        return redis.getMap(PREFIX + "streams", StringCodec.INSTANCE);
    }

    public String claimStream(String streamName, String operationId) {
        String owner = streamMap().putIfAbsent(streamName, operationId);
        return owner == null ? operationId : owner;
    }

    public String streamOwner(String streamName) {
        return streamMap().get(streamName);
    }

    public void releaseStream(String streamName, String operationId) {
        streamMap().remove(streamName, operationId);
    }

    public void bind(Binding binding) {
        bindingMap().put(binding.deviceId().toString(), JsonUtils.toJsonString(binding));
    }

    public Binding binding(Long id) {
        return JsonUtils.parseObject(bindingMap().get(id.toString()), Binding.class);
    }

    public Collection<Binding> bindings() {
        return bindingMap().readAllValues().stream()
                .map(s -> JsonUtils.parseObject(s, Binding.class))
                .toList();
    }

    /** 短期保存回执，即使界面刷新也可读取本次设备应答。 */
    @Override
    public SubscriptionStatus subscriptionStatus(Long deviceId, String type) {
        var key = redis.<String>getBucket(PREFIX + "subscription:" + deviceId + ":" + type, StringCodec.INSTANCE);
        return JsonUtils.parseObject(key.get(), SubscriptionStatus.class);
    }

    @Override
    public void saveSubscriptionStatus(Long deviceId, String type, SubscriptionStatus status) {
        redis.<String>getBucket(PREFIX + "subscription:" + deviceId + ":" + type, StringCodec.INSTANCE)
                .set(JsonUtils.toJsonString(status), java.time.Duration.ofMinutes(5));
    }

    public void recordMoment(String kind, Long deviceId, long epochMilli, int keep) {
        if (deviceId == null) return;
        var list = redis.<String>getList(PREFIX + "moment:" + kind + ":" + deviceId, StringCodec.INSTANCE);
        list.add(String.valueOf(epochMilli));
        // 只留最近 keep 条：这类数据是给人看趋势的，留全量既没用也占地方。
        int size = list.size();
        if (size > keep) list.trim(size - keep, size - 1);
    }

    public java.util.List<Long> moments(String kind, Long deviceId) {
        if (deviceId == null) return java.util.List.of();
        return redis.<String>getList(PREFIX + "moment:" + kind + ":" + deviceId, StringCodec.INSTANCE)
                .readAll().stream()
                .map(value -> {
                    try { return Long.parseLong(value); } catch (NumberFormatException ex) { return null; }
                })
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    public void unbind(Long id) {
        bindingMap().remove(id.toString());
    }
}
