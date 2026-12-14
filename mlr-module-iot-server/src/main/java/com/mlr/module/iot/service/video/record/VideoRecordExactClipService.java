package com.mlr.module.iot.service.video.record;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.framework.tenant.core.util.TenantUtils;
import com.mlr.module.iot.service.video.record.VideoRecordFileAccessService.ArchiveSource;
import jakarta.annotation.PreDestroy;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_EXACT_CLIP_BUSY_MESSAGE;
import static com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_EXACT_CLIP_EXPIRED_MESSAGE;
import static com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_EXACT_CLIP_UNAVAILABLE_MESSAGE;
import static com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RECORD_METADATA_CHANGED_MESSAGE;

/** 当前实例的短期播放片段，不改变原录像的存储策略。 */
@Service
public class VideoRecordExactClipService implements AutoCloseable {
    private static final long MAX_WINDOW_MS = Duration.ofMinutes(2).toMillis();
    private static final long MAX_SOURCE_MS = Duration.ofHours(1).toMillis();
    private static final long MAX_SOURCE_BYTES = 512L * 1024 * 1024;
    private static final long MAX_INPUT_BYTES = 2L * MAX_SOURCE_BYTES;
    private static final int MAX_SOURCES = 4;
    private static final int MAX_JOBS = 8;
    private static final long MAX_STAGED_BYTES = 2 * VideoRecordClipWorker.MAX_OUTPUT_BYTES;
    private static final long READY_MS = Duration.ofMinutes(5).toMillis();
    private static final long PENDING_MS = Duration.ofMinutes(1).toMillis();
    private static final long FAILED_MS = Duration.ofSeconds(30).toMillis();

    private final VideoRecordWindowService windows;
    private final VideoRecordFileAccessService files;
    private final VideoRecordClipWorker worker;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<WindowKey, Job> jobs = new LinkedHashMap<>();
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new SynchronousQueue<>(), work -> {
                Thread thread = new Thread(work, "video-exact-clip");
                thread.setDaemon(true);
                return thread;
            });

    @Autowired
    public VideoRecordExactClipService(VideoRecordWindowService windows, VideoRecordFileAccessService files,
                                       VideoRecordClipWorker worker) {
        this(windows, files, worker, Clock.systemUTC());
    }

    VideoRecordExactClipService(VideoRecordWindowService windows, VideoRecordFileAccessService files,
                                VideoRecordClipWorker worker, Clock clock) {
        this.windows = windows;
        this.files = files;
        this.worker = worker;
        this.clock = clock;
        executor.allowCoreThreadTimeOut(true);
    }

    public Status status(long channel, long start, long end, boolean offerPreparation) {
        WindowKey key = key(channel, start, end);
        if (!offerPreparation) return new Status(false, null, null);
        Job job = find(key);
        if (job != null && current(job.selection)) {
            return describe(job);
        }
        if (job != null) remove(job);
        return new Status(plan(key) != null, null, null);
    }

    public Status prepare(long channel, long start, long end) {
        WindowKey key = key(channel, start, end);
        Selection selection = plan(key);
        if (selection == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, VIDEO_EXACT_CLIP_UNAVAILABLE_MESSAGE);
        }
        return enqueue(key, selection);
    }

    public byte[] content(String clipId, String expectedVersion) {
        long actor = files.requireCurrentQueryUser();
        long tenant = TenantContextHolder.getRequiredTenantId();
        if (clipId == null || !clipId.matches("[0-9a-f]{32}")) throw expired();
        Job job = findById(tenant, actor, clipId);
        if (job == null) throw expired();
        var result = job.result;
        if (expectedVersion == null || !result.clip.metadataVersion().equals(expectedVersion) || !current(job.selection)) {
            throw changed();
        }
        if (find(job.key) != job) throw expired();
        return result.bytes;
    }

    private WindowKey key(long channel, long start, long end) {
        return new WindowKey(TenantContextHolder.getRequiredTenantId(), files.requireCurrentQueryUser(),
                channel, start, end);
    }

    private Selection plan(WindowKey key) {
        if (key.channel < 1 || key.start < 1 || key.end <= key.start || key.end - key.start > MAX_WINDOW_MS) return null;
        Map<Long, List<SourceInput>> byNode = new LinkedHashMap<>();
        for (var candidate : windows.clipCandidates(key.channel, key.start, key.end)) {
            Long node = candidate.row().getMediaServerId();
            if (node == null || !worker.available(node) || candidate.end() - candidate.start() > MAX_SOURCE_MS) continue;
            ArchiveSource source;
            try {
                source = files.exactClipSource(candidate.row());
            } catch (RuntimeException invalidSource) {
                continue;
            }
            if (source == null || source.nodeId() != node || !worker.available(node, source.archiveRoot())
                    || source.sizeBytes() < 1
                    || source.sizeBytes() > MAX_SOURCE_BYTES) continue;
            byNode.computeIfAbsent(node, ignored -> new ArrayList<>())
                    .add(new SourceInput(source, candidate.start(), candidate.end()));
        }
        for (var group : byNode.entrySet()) {
            var chain = coveringChain(group.getValue(), key.start, key.end);
            if (chain != null && (chain.sources.getFirst().start < key.start || chain.sources.getLast().end > key.end)) {
                return new Selection(group.getKey(), chain.sources);
            }
        }
        return null;
    }

    /** 只接受原文件自然接续的时间链；首尾按所需窗口截取。 */
    private static Chain coveringChain(List<SourceInput> sources, long start, long end) {
        Map<Long, Chain> byStart = new HashMap<>();
        for (SourceInput source : sources.reversed()) {
            long boundary = Math.min(end, source.end);
            Chain tail = byStart.get(boundary);
            if (boundary < end && (tail == null || tail.sources.size() >= MAX_SOURCES)) continue;
            long bytes = source.source.sizeBytes() + (tail == null ? 0 : tail.bytes);
            if (bytes > MAX_INPUT_BYTES) continue;
            List<SourceInput> selected = new ArrayList<>();
            selected.add(source);
            if (tail != null) selected.addAll(tail.sources);
            long effectiveStart = Math.max(start, source.start);
            var existing = byStart.get(effectiveStart);
            if (existing == null || existing.sources.size() > selected.size()
                    || (existing.sources.size() == selected.size() && existing.bytes > bytes)) {
                byStart.put(effectiveStart, new Chain(List.copyOf(selected), bytes));
            }
        }
        return byStart.get(start);
    }

    private boolean current(Selection selection) {
        if (!worker.available(selection.node)) return false;
        try {
            return selection.inputs.stream().allMatch(input ->
                    worker.available(selection.node, input.source.archiveRoot())
                    && input.source.equals(files.exactClipSource(input.source.recordId())));
        } catch (RuntimeException missingOrChanged) {
            return false;
        }
    }

    private synchronized Status enqueue(WindowKey key, Selection selection) {
        sweep();
        Job previous = jobs.get(key);
        if (previous != null && previous.selection.equals(selection) && previous.result.state != PreparationState.FAILED) {
            return describe(previous);
        }
        if (jobs.size() >= MAX_JOBS && previous == null && !evictOldestFinished()) throw busy();
        Job job = new Job(key, selection, new Result(PreparationState.PREPARING, null, null, clock.millis() + PENDING_MS));
        jobs.put(key, job);
        try {
            executor.execute(() -> TenantUtils.execute(key.tenant, () -> render(job)));
        } catch (RejectedExecutionException full) {
            jobs.remove(key, job);
            if (previous != null) jobs.put(key, previous);
            throw busy();
        }
        return describe(job);
    }

    private void render(Job job) {
        try {
            if (!current(job.selection)) {
                finish(job, new Result(PreparationState.FAILED, null, null, clock.millis() + FAILED_MS));
                return;
            }
            var key = job.key;
            var inputs = job.selection.inputs.stream().map(input -> new VideoRecordClipWorker.Input(
                    input.source.archiveKey(), input.start, input.end, input.source.sizeBytes())).toList();
            byte[] output = worker.render(key.tenant, job.selection.node, key.start, key.end, inputs);
            if (output.length > VideoRecordClipWorker.MAX_OUTPUT_BYTES || !current(job.selection)) {
                finish(job, new Result(PreparationState.FAILED, null, null, clock.millis() + FAILED_MS));
                return;
            }
            byte[] identity = new byte[16];
            random.nextBytes(identity);
            long expiry = clock.millis() + READY_MS;
            DerivedClip clip = new DerivedClip("DERIVED", HexFormat.of().formatHex(identity), key.start, key.end,
                    VideoRecordClipWorker.sha256(output), expiry);
            finish(job, new Result(PreparationState.READY, clip, output, expiry));
        } catch (RuntimeException failure) {
            finish(job, new Result(PreparationState.FAILED, null, null, clock.millis() + FAILED_MS));
        }
    }

    private synchronized void finish(Job job, Result result) {
        if (find(job.key) != job) return;
        if (result.bytes != null) {
            while (stagedBytes() + result.bytes.length > MAX_STAGED_BYTES && evictOldestFinished()) {
                // 只淘汰已完成的短期结果，保留正在生成的工作。
            }
        }
        job.result = result;
    }

    private long stagedBytes() {
        return jobs.values().stream().map(job -> job.result.bytes).filter(bytes -> bytes != null)
                .mapToLong(bytes -> bytes.length).sum();
    }

    private boolean evictOldestFinished() {
        var entries = jobs.values().iterator();
        while (entries.hasNext()) {
            if (entries.next().result.state != PreparationState.PREPARING) {
                entries.remove();
                return true;
            }
        }
        return false;
    }

    private synchronized Job find(WindowKey key) {
        sweep();
        return jobs.get(key);
    }

    private synchronized Job findById(long tenant, long actor, String clipId) {
        sweep();
        return jobs.values().stream().filter(job -> job.key.tenant == tenant && job.key.actor == actor
                && job.result.clip != null && job.result.clip.clipId().equals(clipId)).findFirst().orElse(null);
    }

    private synchronized void remove(Job job) {
        jobs.remove(job.key, job);
    }

    @Scheduled(fixedDelay = 30_000)
    synchronized void sweep() {
        long now = clock.millis();
        jobs.values().removeIf(job -> job.result.expiresAt <= now);
    }

    private static Status describe(Job job) {
        var result = job.result;
        return new Status(true, result.state, result.clip);
    }

    private static ResponseStatusException expired() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, VIDEO_EXACT_CLIP_EXPIRED_MESSAGE);
    }

    private static ResponseStatusException changed() {
        return new ResponseStatusException(HttpStatus.CONFLICT, VIDEO_RECORD_METADATA_CHANGED_MESSAGE);
    }

    private static ResponseStatusException busy() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, VIDEO_EXACT_CLIP_BUSY_MESSAGE);
    }

    @PreDestroy
    @Override
    public synchronized void close() {
        executor.shutdownNow();
        jobs.clear();
    }

    public enum PreparationState { PREPARING, READY, FAILED }
    public record Status(boolean preparationAvailable, PreparationState state, DerivedClip derivedClip) {}
    public record DerivedClip(String kind, String clipId, long startTimeMs, long endTimeMs, String metadataVersion,
                              long expiresAtMs) {}

    private record WindowKey(long tenant, long actor, long channel, long start, long end) {}
    private record SourceInput(ArchiveSource source, long start, long end) {}
    private record Chain(List<SourceInput> sources, long bytes) {}
    private record Selection(long node, List<SourceInput> inputs) {}
    private record Result(PreparationState state, DerivedClip clip, byte[] bytes, long expiresAt) {}

    private static final class Job {
        final WindowKey key;
        final Selection selection;
        volatile Result result;
        Job(WindowKey key, Selection selection, Result result) {
            this.key = key;
            this.selection = selection;
            this.result = result;
        }
    }
}
