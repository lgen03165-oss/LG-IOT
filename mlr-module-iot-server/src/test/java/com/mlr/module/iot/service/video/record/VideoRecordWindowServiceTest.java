package com.mlr.module.iot.service.video.record;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.CHANNEL_NOT_EXISTS;
import static com.mlr.module.iot.service.video.record.VideoRecordWindowService.Coverage.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VideoRecordWindowServiceTest {
    private static final long CHANNEL = 3L;
    private static final long START = Instant.parse("2026-11-12T04:00:00Z").toEpochMilli();
    private static final long END = START + 10_000;
    private static final String VERSION = "a".repeat(64);

    private final VideoChannelService channels = mock(VideoChannelService.class);
    private final VideoRecordMapper records = mock(VideoRecordMapper.class);
    private final VideoRecordFileAccessService files = mock(VideoRecordFileAccessService.class);
    private final VideoRecordWindowService service = new VideoRecordWindowService(channels, records, files);

    @BeforeEach
    void setup() {
        TenantContextHolder.setTenantId(124L);
    }

    @AfterEach
    void clear() {
        TenantContextHolder.clear();
    }

    @Test
    void fullCoverageUsesExactContiguousFilesAndNeverReturnsCrossingFiles() {
        var crossing = row(7, START - 1, END + 1);
        var first = row(8, START, START + 2_500);
        var second = row(9_007_199_254_740_993L, START + 2_500, END);
        var duplicate = row(10, START + 500, START + 2_000);
        givenRows(List.of(crossing, first, duplicate, second));
        when(files.appContentMetadataVersion(first)).thenReturn(VERSION);
        when(files.appContentMetadataVersion(second)).thenReturn(VERSION);

        var window = service.find(CHANNEL, START, END);
        assertEquals(FULL, window.coverage());
        assertEquals("3", window.channelId());
        assertEquals(List.of("8", "9007199254740993"),
                window.clips().stream().map(VideoRecordWindowService.Clip::recordId).toList());
        assertEquals(VERSION, window.clips().getFirst().metadataVersion());
        verify(files, never()).appContentMetadataVersion(crossing);
        verify(files, never()).appContentMetadataVersion(duplicate);
        verify(channels).getChannel(CHANNEL);
    }

    @Test
    void completeChainCanAvoidAnOverlappingDeadEnd() {
        var deadEnd = row(7, START, START + 2_600);
        var first = row(8, START, START + 2_500);
        var second = row(9, START + 2_500, END);
        givenRows(List.of(deadEnd, first, second));
        when(files.appContentMetadataVersion(first)).thenReturn(VERSION);
        when(files.appContentMetadataVersion(second)).thenReturn(VERSION);

        var window = service.find(CHANNEL, START, END);
        assertEquals(FULL, window.coverage());
        assertEquals(List.of("8", "9"),
                window.clips().stream().map(VideoRecordWindowService.Clip::recordId).toList());
        verify(files, never()).appContentMetadataVersion(deadEnd);
    }

    @Test
    void gapsReturnOnlySafeWholeFilesAsPartial() {
        var first = row(8, START + 100, START + 200);
        var pending = row(9, START + 200, END);
        pending.setExtra(Map.of("_record_task_id", 10));
        givenRows(List.of(first, pending));
        when(files.appContentMetadataVersion(first)).thenReturn(VERSION);

        var window = service.find(CHANNEL, START, END);
        assertEquals(PARTIAL, window.coverage());
        assertEquals(List.of(new VideoRecordWindowService.Clip("8", START + 100, START + 200, 2048, VERSION)),
                window.clips());
        verify(files, never()).appContentMetadataVersion(pending);
    }

    @Test
    void crossingAndMissingWindowsExposeNoFileIdentity() {
        givenRows(List.of(row(8, START - 100, END)));
        var crossing = service.find(CHANNEL, START, END);
        assertEquals(CLIP_REQUIRED, crossing.coverage());
        assertTrue(crossing.clips().isEmpty());
        givenRows(List.of());
        assertEquals(MISSING, service.find(CHANNEL, START, END).coverage());
        verifyNoInteractions(files);
    }

    @Test
    void rejectsInvalidOrUnauthorizedChannelBeforeQuerying() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.find(CHANNEL, END, START)).getStatusCode());
        when(channels.getChannel(CHANNEL)).thenThrow(exception(CHANNEL_NOT_EXISTS));
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> service.find(CHANNEL, START, END)).getStatusCode());
        verifyNoInteractions(records, files);
    }

    @Test
    void rejectsCrossTenantAndTruncatedIndex() {
        var foreign = row(8, START, END);
        foreign.setTenantId(125L);
        givenRows(List.of(foreign));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertThrows(ResponseStatusException.class,
                () -> service.find(CHANNEL, START, END)).getStatusCode());
        givenRows(Collections.nCopies(33, row(9, START, END)));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertThrows(ResponseStatusException.class,
                () -> service.find(CHANNEL, START, END)).getStatusCode());
        verifyNoInteractions(files);
    }

    private void givenRows(List<VideoRecordDO> rows) {
        when(records.selectForExactWindow(CHANNEL, local(START), local(END), 33)).thenReturn(rows);
    }

    private static VideoRecordDO row(long id, long start, long end) {
        VideoRecordDO row = new VideoRecordDO();
        row.setId(id);
        row.setTenantId(124L);
        row.setChannelId(CHANNEL);
        row.setApp("rtp");
        row.setStream("camera-stream");
        row.setStartTime(local(start));
        row.setEndTime(local(end));
        row.setDurationMs(end - start);
        row.setFileSize(2048L);
        return row;
    }

    private static LocalDateTime local(long epoch) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epoch), ZoneId.systemDefault());
    }
}
