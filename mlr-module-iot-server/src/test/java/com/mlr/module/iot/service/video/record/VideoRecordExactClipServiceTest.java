package com.mlr.module.iot.service.video.record;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VideoRecordExactClipServiceTest {
    private static final long CHANNEL = 3L;
    private static final long START = 1_700_000_000_000L;
    private static final long END = START + 2_000L;
    private static final String SOURCE_VERSION = "a".repeat(64);

    private final VideoRecordWindowService windows = mock(VideoRecordWindowService.class);
    private final VideoRecordFileAccessService files = mock(VideoRecordFileAccessService.class);
    private final VideoRecordClipWorker worker = mock(VideoRecordClipWorker.class);
    private final VideoRecordExactClipService clips = new VideoRecordExactClipService(windows, files, worker, Clock.systemUTC());

    @AfterEach
    void cleanup() {
        clips.close();
        TenantContextHolder.clear();
    }

    @Test
    void schedulesOnceAndRechecksTenantActorAndSourceOnRead() throws Exception {
        TenantContextHolder.setTenantId(124L);
        when(files.requireCurrentQueryUser()).thenReturn(11L);
        var record = new VideoRecordDO();
        record.setId(7L);
        record.setMediaServerId(9L);
        var source = new VideoRecordFileAccessService.ArchiveSource(7L, 9L, "/recording/archive", "rtp/camera/file.mp4", 2_048L, SOURCE_VERSION);
        when(files.exactClipSource(record)).thenReturn(source);
        when(files.exactClipSource(7L)).thenReturn(source);
        when(worker.available(9L)).thenReturn(true);
        when(worker.available(9L, "/recording/archive")).thenReturn(true);
        when(windows.clipCandidates(CHANNEL, START, END))
                .thenReturn(List.of(new VideoRecordWindowService.Candidate(record, START - 100, END + 100)));

        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        byte[] data = {1, 2, 3};
        when(worker.render(eq(124L), eq(9L), eq(START), eq(END), anyList())).thenAnswer(call -> {
            entered.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return data;
        });

        assertEquals(VideoRecordExactClipService.PreparationState.PREPARING, clips.prepare(CHANNEL, START, END).state());
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertEquals(VideoRecordExactClipService.PreparationState.PREPARING, clips.prepare(CHANNEL, START, END).state());
        release.countDown();
        VideoRecordExactClipService.DerivedClip ready = null;
        for (int attempt = 0; attempt < 100 && ready == null; attempt++) {
            ready = clips.status(CHANNEL, START, END, true).derivedClip();
            if (ready == null) Thread.sleep(10);
        }
        assertNotNull(ready);
        var prepared = ready;
        assertEquals(START, prepared.startTimeMs());
        assertEquals(END, prepared.endTimeMs());
        assertArrayEquals(data, clips.content(prepared.clipId(), prepared.metadataVersion()));
        verify(worker, times(1)).render(eq(124L), eq(9L), eq(START), eq(END), anyList());

        when(files.requireCurrentQueryUser()).thenReturn(12L);
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> clips.content(prepared.clipId(), prepared.metadataVersion())).getStatusCode());
        when(files.requireCurrentQueryUser()).thenReturn(11L);
        when(files.exactClipSource(7L)).thenReturn(new VideoRecordFileAccessService.ArchiveSource(
                7L, 9L, "/recording/archive", "rtp/camera/file.mp4", 2_049L, "b".repeat(64)));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> clips.content(prepared.clipId(), prepared.metadataVersion())).getStatusCode());
    }
}
