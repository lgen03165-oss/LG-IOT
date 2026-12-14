package com.mlr.module.iot.service.video.recordtask;

import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoRuntimeReqVO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.dataobject.video.recordtask.*;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.dal.mysql.video.recordtask.*;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import org.junit.jupiter.api.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import java.time.LocalDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 隔离回归只证明受理与状态保护，不替代真实数据库事务与录像验收。 */
class VideoRecordTaskServiceTest {
    VideoRecordTaskMapper tasks = mock(VideoRecordTaskMapper.class);
    VideoRecordTaskFileMapper files = mock(VideoRecordTaskFileMapper.class);
    VideoChannelMapper channels = mock(VideoChannelMapper.class);
    VideoRecordMapper records = mock(VideoRecordMapper.class);
    PermissionCommonApi permissions = mock(PermissionCommonApi.class);
    VideoRuntimeProperties properties = new VideoRuntimeProperties();
    VideoRecordTaskService service;
    VideoRuntimeReqVO request;
    VideoRecordTaskDO saved;

    @BeforeEach void setup() {
        properties.setRecordTasksEnabled(true);
        properties.setEnabled(true);
        TenantContextHolder.setTenantId(1L);
        LoginUser user = new LoginUser(); user.setId(7L); user.setTenantId(1L);
        SecurityFrameworkUtils.setLoginUser(user, new org.springframework.mock.web.MockHttpServletRequest());
        when(permissions.hasAnyPermissions(eq(7L), any(String[].class))).thenReturn(CommonResult.success(true));
        VideoChannelDO channel = new VideoChannelDO(); channel.setId(10L); channel.setTenantId(1L);
        when(channels.selectById(10L)).thenReturn(channel);
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        service = new VideoRecordTaskService(tasks, files, channels, records, permissions, properties, manager);
        request = new VideoRuntimeReqVO(); request.setChannelId(10L); request.setRequestId("request-1");
        request.setStartTime(LocalDateTime.of(2026, 10, 1, 0, 0)); request.setEndTime(request.getStartTime().plusMinutes(1));
        when(tasks.insert(any(VideoRecordTaskDO.class))).thenAnswer(call -> { saved = call.getArgument(0); saved.setId(20L); return 1; });
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); TenantContextHolder.clear(); }
    VideoRecordTaskDO prepare() { return service.prepareDeviceDownload(request, "op1", 3L, "rtp", "stream1", "gen1"); }
    @Test void duplicateRequestKeepsOriginalOperationAndTerminalState() {
        VideoRecordTaskDO original = prepare(); original.setState("FAILED");
        when(tasks.selectByRequest(1L, 7L, "request-1")).thenReturn(original);
        assertSame(original, service.prepareDeviceDownload(request, "op2", 3L, "rtp", "stream2", "gen2"));
        assertEquals("op1", original.getOperationId()); verify(tasks, times(1)).insert(any(VideoRecordTaskDO.class));
    }
    @Test void duplicateRequestRejectsChangedHash() {
        VideoRecordTaskDO original = prepare(); when(tasks.selectByRequest(1L, 7L, "request-1")).thenReturn(original);
        request.setEndTime(request.getEndTime().plusSeconds(1)); assertThrows(ServiceException.class, this::prepare);
    }
    @Test void uniqueConflictRecoversWinnerAfterNewTransactionRollsBack() {
        VideoRecordTaskDO original = prepare();
        when(tasks.selectByRequest(1L, 7L, "request-1")).thenReturn(null, null, original);
        when(tasks.insert(any(VideoRecordTaskDO.class))).thenThrow(new org.springframework.dao.DuplicateKeyException("唯一请求冲突"));
        assertSame(original, service.prepareDeviceDownload(request, "op2", 3L, "rtp", "stream2", "gen2"));
        assertEquals("op1", original.getOperationId());
    }
    @Test void lookupChecksHashWithoutCreatingTask() {
        assertNull(service.findDeviceDownload(request)); verify(tasks, never()).insert(any(VideoRecordTaskDO.class));
        VideoRecordTaskDO original = prepare(); when(tasks.selectByRequest(1L, 7L, "request-1")).thenReturn(original);
        assertSame(original, service.findDeviceDownload(request)); request.setDownloadSpeed(2);
        assertThrows(ServiceException.class, () -> service.findDeviceDownload(request));
    }
    @Test void disabledNeverTouchesNewTables() {
        properties.setRecordTasksEnabled(false); assertThrows(ServiceException.class, this::prepare);
        assertThrows(ServiceException.class, () -> service.findDeviceDownload(request));
        assertThrows(ServiceException.class, () -> service.prepareCloudPack(10L, request.getStartTime(), request.getEndTime(), "pack", java.util.List.of(9L)));
        assertThrows(ServiceException.class, () -> service.get(20L));
        assertThrows(ServiceException.class, () -> service.cancel(20L));
        assertFalse(service.hasHeldInput(1L, 9L));
        assertNull(service.sourceForRecordHook(3L, "rtp", "stream1"));
        assertFalse(service.beginDeviceSubmission(1L, "op1"));
        service.recordTransferEnded(1L, "op1");
        service.markRecordingRequested(1L, "op1");
        service.markRecordingStopped(1L, "op1");
        service.markSubmissionUnknown(1L, "op1", "关闭验证");
        service.markFailed(1L, "op1", "关闭验证");
        service.recordReleased(1L, "op1");
        service.releaseInputHolds(1L, 20L);
        verifyNoInteractions(tasks, files);
    }
    @Test void disabledRuntimeOrTenantRejectsBeforeTables() {
        properties.setEnabled(false); assertThrows(ServiceException.class, this::prepare);
        properties.setEnabled(true); properties.getDisabledTenants().add(1L); assertThrows(ServiceException.class, this::prepare);
        verifyNoInteractions(tasks, files, channels);
    }
    @Test void deletedChannelRejected() {
        VideoChannelDO deleted = new VideoChannelDO(); deleted.setTenantId(1L); deleted.setDeleted(true);
        when(channels.selectById(10L)).thenReturn(deleted); assertThrows(ServiceException.class, this::prepare);
        verifyNoInteractions(tasks, files);
    }
    @Test void sourceLengthAndCharactersRejectedBeforeInsert() {
        assertThrows(ServiceException.class, () -> service.prepareDeviceDownload(request, "o".repeat(129), 3L, "rtp", "s", "g"));
        assertThrows(ServiceException.class, () -> service.prepareDeviceDownload(request, "o", 3L, "a".repeat(65), "s", "g"));
        assertThrows(ServiceException.class, () -> service.prepareDeviceDownload(request, "o", 3L, "rtp", "s".repeat(256), "g"));
        assertThrows(ServiceException.class, () -> service.prepareDeviceDownload(request, "o", 3L, "rtp", "s", "g".repeat(65)));
        assertThrows(ServiceException.class, () -> service.prepareDeviceDownload(request, "o", 3L, "rtp", "../s", "g"));
        verifyNoInteractions(tasks, files);
    }
    @Test void firstScheduleLeavesSynchronousSubmissionWindow() {
        LocalDateTime before = LocalDateTime.now(); VideoRecordTaskDO task = prepare();
        assertFalse(task.getNextAttemptAt().isBefore(before.plusSeconds(properties.getRecordTaskClaimSeconds())));
    }
    @Test void tenantMismatchStopsBeforeDatabase() {
        TenantContextHolder.setTenantId(2L); assertThrows(ServiceException.class, this::prepare); verifyNoInteractions(tasks, files, channels);
    }
    @Test void foreignChannelRejected() {
        VideoChannelDO foreign = new VideoChannelDO(); foreign.setTenantId(2L); when(channels.selectById(10L)).thenReturn(foreign);
        assertThrows(ServiceException.class, this::prepare); verifyNoInteractions(tasks, files);
    }
    @Test void revokedPermissionRejectsDuplicateRequest() {
        prepare(); when(permissions.hasAnyPermissions(eq(7L), any(String[].class))).thenReturn(CommonResult.success(false));
        assertThrows(ServiceException.class, this::prepare); verify(tasks, times(1)).insert(any(VideoRecordTaskDO.class));
    }
    @Test void otherRequesterCannotReadOrCancel() {
        when(tasks.selectOwnedForUpdate(1L, 7L, 20L)).thenReturn(null);
        assertThrows(ServiceException.class, () -> service.get(20L)); assertThrows(ServiceException.class, () -> service.cancel(20L));
    }
    @Test void revokedPermissionStopsQueryAndCancelBeforeTaskLookup() {
        when(permissions.hasAnyPermissions(eq(7L), any(String[].class))).thenReturn(CommonResult.success(false));
        assertThrows(ServiceException.class, () -> service.get(20L)); assertThrows(ServiceException.class, () -> service.cancel(20L));
        verifyNoInteractions(tasks, files);
    }
    @Test void unknownCancelSavesIntentWithoutPretendingCleanup() {
        VideoRecordTaskDO task = prepare(); task.setState("SUBMISSION_UNKNOWN");
        when(tasks.selectOwnedForUpdate(1L, 7L, 20L)).thenReturn(task);
        service.cancel(20L); assertEquals("SUBMISSION_UNKNOWN", task.getState()); assertTrue(task.getCancelRequested());
        when(tasks.selectByOperation(1L, "op1")).thenReturn(task); when(tasks.selectForUpdate(1L, 20L)).thenReturn(task);
        service.recordReleased(1L, "op1"); verify(files, never()).releaseHolds(anyLong(), anyLong()); assertTrue(task.getCleanupRequired());
    }
    @Test void transferEndIsIdempotentAndLateCallbackCannotFlipTerminalState() {
        VideoRecordTaskDO task = prepare(); when(tasks.selectByOperation(1L, "op1")).thenReturn(task);
        when(tasks.selectForUpdate(1L, 20L)).thenReturn(task); service.recordTransferEnded(1L, "op1");
        LocalDateTime ended = task.getTransferEndedAt(); service.recordTransferEnded(1L, "op1"); assertEquals(ended, task.getTransferEndedAt());
        assertEquals("FINALIZING", task.getState()); task.setState("FAILED"); service.recordTransferEnded(1L, "op1"); assertEquals("FAILED", task.getState());
        service.markRecordingRequested(1L, "op1"); assertEquals("FAILED", task.getState());
    }
    VideoRecordDO input(long id, long node, int minute) {
        VideoRecordDO record = new VideoRecordDO(); record.setId(id); record.setTenantId(1L); record.setChannelId(10L);
        record.setMediaServerId(node); record.setApp("rtp"); record.setStream("s"); record.setFilePath("/record/" + id + ".mp4");
        record.setFileSize(100L); record.setDurationMs(1000L); record.setStartTime(request.getStartTime().plusMinutes(minute));
        record.setEndTime(record.getStartTime().plusSeconds(1)); return record;
    }
    @Test void cloudInputsFrozenInChronologicalOrderWithoutContentDigest() {
        when(records.selectForUpdate(9L)).thenReturn(input(9L, 3L, 0)); when(records.selectForUpdate(8L)).thenReturn(input(8L, 3L, 1));
        List<VideoRecordTaskFileDO> frozen = new ArrayList<>(); when(files.insert(any(VideoRecordTaskFileDO.class))).thenAnswer(call -> { frozen.add(call.getArgument(0)); return 1; });
        service.prepareCloudPack(10L, request.getStartTime(), request.getEndTime().plusMinutes(1), "pack-1", List.of(8L, 9L));
        assertEquals(List.of(9L, 8L), frozen.stream().map(VideoRecordTaskFileDO::getRecordId).toList());
        assertTrue(frozen.stream().allMatch(f -> Boolean.TRUE.equals(f.getHeld()) && f.getMetadataVersion() != null && f.getContentDigest() == null && f.getVerifiedAt() == null));
    }
    @Test void cloudRequestHashIncludesCanonicalInputSetAndPackSourceIsUnique() {
        when(records.selectForUpdate(9L)).thenReturn(input(9L, 3L, 0)); when(records.selectForUpdate(8L)).thenReturn(input(8L, 3L, 0));
        VideoRecordTaskDO first = service.prepareCloudPack(10L, request.getStartTime(), request.getEndTime(), "pack-1", List.of(8L, 9L));
        when(tasks.selectByRequest(1L, 7L, "pack-1")).thenReturn(first);
        assertSame(first, service.prepareCloudPack(10L, request.getStartTime(), request.getEndTime(), "pack-1", List.of(9L, 8L)));
        assertThrows(ServiceException.class, () -> service.prepareCloudPack(10L, request.getStartTime(), request.getEndTime(), "pack-1", List.of(9L)));
        VideoRecordTaskDO second = service.prepareCloudPack(10L, request.getStartTime(), request.getEndTime(), "pack-2", List.of(8L, 9L));
        assertNotEquals(first.getStream(), second.getStream()); assertTrue(first.getStream().startsWith("pack_"));
    }
    @Test void deletedInputOrUnsafePathRejectsBeforePersistence() {
        VideoRecordDO record = input(9L, 3L, 0); when(records.selectForUpdate(9L)).thenReturn(record);
        record.setDeleted(true); assertThrows(ServiceException.class, () -> service.prepareCloudPack(10L, request.getStartTime(), request.getEndTime(), "pack-1", List.of(9L)));
        record.setDeleted(false);
        for (String path : List.of("relative.mp4", "/record/../a.mp4", "/record/%2e%2e/a.mp4", "/record/a" + (char) 0 + ".mp4", "//node/a.mp4", "/record/a.mp4?x=1", "/record/./a.mp4")) {
            record.setFilePath(path); assertThrows(ServiceException.class, () -> service.prepareCloudPack(10L, request.getStartTime(), request.getEndTime(), "pack-1", List.of(9L)));
        }
        verify(tasks, never()).insert(any(VideoRecordTaskDO.class)); verify(files, never()).insert(any(VideoRecordTaskFileDO.class));
    }
    @Test void backgroundUsesTaskTenantAndRestoresCallerContext() {
        VideoRecordTaskDO task = prepare(); TenantContextHolder.setTenantId(2L); TenantContextHolder.setIgnore(true);
        when(tasks.selectByOperation(1L, "op1")).thenAnswer(call -> {
            assertEquals(1L, TenantContextHolder.getTenantId()); assertFalse(TenantContextHolder.isIgnore()); return task;
        });
        when(tasks.selectForUpdate(1L, 20L)).thenReturn(task); service.markFailed(1L, "op1", "MEDIA_ERROR");
        assertEquals(2L, TenantContextHolder.getTenantId()); assertTrue(TenantContextHolder.isIgnore());
        when(files.countHeldByRecord(1L, 9L)).thenAnswer(call -> { assertEquals(1L, TenantContextHolder.getTenantId()); return 1L; });
        assertTrue(service.hasHeldInput(1L, 9L)); assertEquals(2L, TenantContextHolder.getTenantId());
    }
    @Test void crossNodeInputsRejectWholePack() {
        when(records.selectForUpdate(9L)).thenReturn(input(9L, 3L, 0)); when(records.selectForUpdate(8L)).thenReturn(input(8L, 4L, 0));
        assertThrows(ServiceException.class, () -> service.prepareCloudPack(10L, request.getStartTime(), request.getEndTime(), "pack-1", List.of(8L, 9L)));
        verify(tasks, never()).insert(any(VideoRecordTaskDO.class)); verify(files, never()).insert(any(VideoRecordTaskFileDO.class));
    }
    @Test void failureDoesNotReleaseInputHolds() {
        VideoRecordTaskDO task = prepare(); when(tasks.selectByOperation(1L, "op1")).thenReturn(task); when(tasks.selectForUpdate(1L, 20L)).thenReturn(task);
        service.markFailed(1L, "op1", "MEDIA_ERROR"); when(files.countHeldByRecord(1L, 9L)).thenReturn(1L);
        assertTrue(service.hasHeldInput(1L, 9L)); verify(files, never()).releaseHolds(anyLong(), anyLong());
    }
    @Test void explicitCleanupReleasesOnlyTerminalTask() {
        VideoRecordTaskDO task = prepare(); when(tasks.selectByOperation(1L, "op1")).thenReturn(task); when(tasks.selectForUpdate(1L, 20L)).thenReturn(task);
        service.recordReleased(1L, "op1"); verify(files, never()).releaseHolds(anyLong(), anyLong());
        service.markFailed(1L, "op1", "MEDIA_ERROR"); service.recordReleased(1L, "op1");
        assertFalse(task.getCleanupRequired()); verify(files).releaseHolds(1L, 20L);
    }
}
