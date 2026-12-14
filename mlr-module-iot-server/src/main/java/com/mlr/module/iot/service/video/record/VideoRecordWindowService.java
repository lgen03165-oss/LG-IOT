package com.mlr.module.iot.service.video.record;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RECORD_WINDOW_INVALID_MESSAGE;
import static com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RECORD_WINDOW_UNAVAILABLE_MESSAGE;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.CHANNEL_NOT_EXISTS;

/** Finds completed cloud files whose indexed boundaries fit a single authorized channel and window. */
@Service
@RequiredArgsConstructor
public class VideoRecordWindowService {
    private static final int MAX_RECORDS = 32;
    private static final long MAX_WINDOW_MS = Duration.ofDays(1).toMillis();

    private final VideoChannelService channels;
    private final VideoRecordMapper records;
    private final VideoRecordFileAccessService files;

    public Window find(long channelId, long startTimeMs, long endTimeMs) {
        var candidates = new ArrayList<Candidate>();
        boolean crossing = false;
        for (var candidate : clipCandidates(channelId, startTimeMs, endTimeMs)) {
            if (candidate.start() < startTimeMs || candidate.end() > endTimeMs) {
                crossing = true;
            } else {
                candidates.add(candidate);
            }
        }

        List<Candidate> selected = completeChain(candidates, startTimeMs, endTimeMs);
        Coverage coverage;
        if (!selected.isEmpty()) {
            coverage = Coverage.FULL;
        } else if (!candidates.isEmpty()) {
            selected = new ArrayList<>();
            long cursor = startTimeMs;
            for (Candidate candidate : candidates) {
                if (candidate.start() >= cursor) {
                    selected.add(candidate);
                    cursor = candidate.end();
                }
            }
            coverage = Coverage.PARTIAL;
        } else {
            coverage = crossing ? Coverage.CLIP_REQUIRED : Coverage.MISSING;
        }
        List<Clip> clips = selected.stream().map(this::playableClip).toList();
        return new Window(Long.toString(channelId), startTimeMs, endTimeMs, coverage, clips);
    }

    List<Candidate> clipCandidates(long channelId, long startTimeMs, long endTimeMs) {
        if (channelId <= 0 || startTimeMs <= 0 || endTimeMs <= startTimeMs
                || endTimeMs - startTimeMs > MAX_WINDOW_MS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, VIDEO_RECORD_WINDOW_INVALID_MESSAGE);
        }
        // The record hook stores local date-times using this same zone.
        ZoneId zone = ZoneId.systemDefault();
        Instant start = Instant.ofEpochMilli(startTimeMs);
        Instant end = Instant.ofEpochMilli(endTimeMs);
        LocalDateTime localStart = LocalDateTime.ofInstant(start, zone);
        LocalDateTime localEnd = LocalDateTime.ofInstant(end, zone);
        var transition = zone.getRules().nextTransition(start.minusNanos(1));
        if (zone.getRules().getValidOffsets(localStart).size() != 1
                || zone.getRules().getValidOffsets(localEnd).size() != 1
                || (transition != null && !transition.getInstant().isAfter(end))
                || localEnd.getYear() > 9999) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, VIDEO_RECORD_WINDOW_INVALID_MESSAGE);
        }
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        try {
            channels.getChannel(channelId);
        } catch (ServiceException ex) {
            if (Objects.equals(ex.getCode(), CHANNEL_NOT_EXISTS.getCode())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, CHANNEL_NOT_EXISTS.getMsg());
            }
            throw ex;
        }
        List<VideoRecordDO> rows;
        try {
            rows = records.selectForExactWindow(channelId, localStart, localEnd, MAX_RECORDS + 1);
        } catch (DataAccessException ex) {
            throw unavailable();
        }
        if (rows.size() > MAX_RECORDS) {
            throw unavailable();
        }

        List<Candidate> candidates = new ArrayList<>();
        for (VideoRecordDO row : rows) {
            if (!Objects.equals(tenantId, row.getTenantId())
                    || !Objects.equals(channelId, row.getChannelId())
                    || Boolean.TRUE.equals(row.getDeleted())) {
                throw unavailable();
            }
            if ((row.getExtra() != null && row.getExtra().containsKey("_record_task_id"))
                    || (row.getStream() != null && row.getStream().contains("_task_"))) {
                continue;
            }
            long recordStart = toEpochMillis(row.getStartTime(), zone);
            long recordEnd = toEpochMillis(row.getEndTime(), zone);
            if (row.getId() == null || row.getId() <= 0 || recordEnd <= recordStart
                    || row.getApp() == null || row.getApp().isBlank()
                    || row.getStream() == null || row.getStream().isBlank()
                    || !Objects.equals(row.getDurationMs(), recordEnd - recordStart)
                    || recordEnd <= startTimeMs || recordStart >= endTimeMs) {
                throw unavailable();
            }
            candidates.add(new Candidate(row, recordStart, recordEnd));
        }
        return List.copyOf(candidates);
    }

    /** With sorted starts and increasing intervals, a backward pass finds an exact chain if one exists. */
    private static List<Candidate> completeChain(List<Candidate> candidates, long start, long end) {
        Map<Long, Candidate> byStart = new HashMap<>();
        for (Candidate candidate : candidates.reversed()) {
            if (candidate.end() == end || byStart.containsKey(candidate.end())) {
                byStart.put(candidate.start(), candidate);
            }
        }
        List<Candidate> result = new ArrayList<>();
        for (Candidate candidate = byStart.get(start); candidate != null; candidate = byStart.get(candidate.end())) {
            result.add(candidate);
        }
        return result;
    }

    private Clip playableClip(Candidate candidate) {
        VideoRecordDO row = candidate.row();
        String version;
        try {
            version = files.appContentMetadataVersion(row);
        } catch (ServiceException | DataAccessException | IllegalArgumentException ex) {
            throw unavailable();
        }
        if (version == null || !version.matches("[0-9a-f]{64}")
                || row.getFileSize() == null || row.getFileSize() <= 0) {
            throw unavailable();
        }
        return new Clip(row.getId().toString(), candidate.start(), candidate.end(), row.getFileSize(), version);
    }

    record Candidate(VideoRecordDO row, long start, long end) {}

    private static long toEpochMillis(LocalDateTime value, ZoneId zone) {
        if (value == null || value.getYear() < 1970 || value.getYear() > 9999
                || value.getNano() % 1_000_000 != 0) {
            throw unavailable();
        }
        var offsets = zone.getRules().getValidOffsets(value);
        if (offsets.size() != 1) {
            throw unavailable();
        }
        return value.toInstant(offsets.getFirst()).toEpochMilli();
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, VIDEO_RECORD_WINDOW_UNAVAILABLE_MESSAGE);
    }

    public enum Coverage { FULL, PARTIAL, CLIP_REQUIRED, MISSING }

    public record Window(String channelId, long startTimeMs, long endTimeMs, Coverage coverage, List<Clip> clips) {}

    public record Clip(String recordId, long startTimeMs, long endTimeMs, long fileSize, String metadataVersion) {}
}
