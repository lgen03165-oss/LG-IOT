package com.mlr.module.iot.service.video.recordtask;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskDO;
import com.mlr.module.iot.dal.mysql.video.recordtask.VideoRecordTaskMapper;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/** 恢复任务的事务边界、可信租户及故障隔离回归。 */
class VideoRecordTaskRecoveryTest {
    private final VideoRecordTaskMapper tasks = mock(VideoRecordTaskMapper.class);
    private final VideoRuntimeService runtime = mock(VideoRuntimeService.class);
    private final VideoRecordTaskService recordTasks = mock(VideoRecordTaskService.class);
    private final VideoRuntimeProperties properties = new VideoRuntimeProperties();
    private final CountingTransactions transactions = new CountingTransactions();
    private final VideoRecordTaskRecovery recovery = new VideoRecordTaskRecovery(tasks, properties, runtime, transactions, recordTasks);

    @AfterEach
    void clearTenant() { TenantContextHolder.clear(); }

    @Test
    void disabledFlagsDoNotTouchDatabaseOrRuntime() {
        recovery.recover();
        properties.setEnabled(true);
        recovery.recover();
        properties.setEnabled(false);
        properties.setRecordTasksEnabled(true);
        recovery.recover();
        verifyNoInteractions(tasks, runtime);
        assertEquals(0, transactions.commits);
    }

    @Test
    void claimCommitsBeforeExternalActionAndRestoresTenant() {
        enable();
        var task = task(1L, 7L);
        when(tasks.claimDue(anyString(), eq(20), anyInt())).thenReturn(List.of(task));
        when(runtime.reconcileDownloadTask(task)).thenAnswer(invocation -> {
            assertEquals(1, transactions.commits);
            assertFalse(transactions.active);
            assertEquals(7L, TenantContextHolder.getRequiredTenantId());
            assertFalse(Boolean.TRUE.equals(TenantContextHolder.isIgnore()));
            return task;
        });
        when(tasks.updateClaimed(task)).thenReturn(0);
        TenantContextHolder.setTenantId(99L);
        recovery.recover();
        assertEquals(99L, TenantContextHolder.getRequiredTenantId());
        assertEquals("SUBMISSION_UNKNOWN", task.getState());
        assertTrue(task.getCleanupRequired());
        verify(tasks).updateClaimed(task);
        verifyNoInteractions(recordTasks);
        assertEquals(2, transactions.commits);
    }

    @Test
    void externalFailureDoesNotStopNextTaskOrExposeException() {
        enable();
        var first = task(1L, 7L);
        var next = task(2L, 8L);
        when(tasks.claimDue(anyString(), eq(20), anyInt())).thenReturn(List.of(first, next));
        when(runtime.reconcileDownloadTask(first)).thenAnswer(invocation -> {
            first.setState("SUCCEEDED");
            first.setCleanupRequired(false);
            throw new IllegalStateException("secret=不得保存");
        });
        when(runtime.reconcileDownloadTask(next)).thenReturn(next);
        recovery.recover();
        verify(runtime).reconcileDownloadTask(next);
        verify(tasks).updateClaimed(first);
        verify(tasks).updateClaimed(next);
        assertEquals("SUBMISSION_UNKNOWN", first.getState());
        assertTrue(first.getCleanupRequired());
        assertEquals("RECORD_TASK_RECOVERY_FAILED", first.getErrorCode());
        assertNotNull(first.getNextAttemptAt());
    }

    @Test
    void disabledTenantKeepsResourcesAndDoesNotRunExternalAction() {
        enable();
        properties.getDisabledTenants().add(7L);
        var task = task(1L, 7L);
        when(tasks.claimDue(anyString(), eq(20), anyInt())).thenReturn(List.of(task));
        recovery.recover();
        verifyNoInteractions(runtime);
        assertTrue(task.getCleanupRequired());
        assertTrue(task.getRecordingRequested());
        assertEquals("SUBMISSION_UNKNOWN", task.getState());
        assertEquals("RECORD_TASK_TENANT_DISABLED", task.getErrorCode());
        verify(tasks).updateClaimed(task);
        verifyNoInteractions(recordTasks);
    }

    @Test
    void databaseWriteFailureDoesNotStopNextTask() {
        enable();
        var first = task(1L, 7L);
        var next = task(2L, 8L);
        when(tasks.claimDue(anyString(), eq(20), anyInt())).thenReturn(List.of(first, next));
        when(runtime.reconcileDownloadTask(first)).thenReturn(first);
        when(runtime.reconcileDownloadTask(next)).thenReturn(next);
        when(tasks.updateClaimed(first)).thenThrow(new IllegalStateException("数据库暂不可用"));
        recovery.recover();
        verify(runtime).reconcileDownloadTask(next);
        verify(tasks).updateClaimed(next);
    }

    @Test
    void invalidTenantNeverExecutesExternalAction() {
        enable();
        var task = task(1L, 0L);
        when(tasks.claimDue(anyString(), eq(20), anyInt())).thenReturn(List.of(task));
        recovery.recover();
        verifyNoInteractions(runtime);
        assertEquals("SUBMISSION_UNKNOWN", task.getState());
        assertTrue(task.getCleanupRequired());
    }

    @Test
    void onlyAcceptedTerminalWriteReleasesInputHolds() {
        enable();
        var stale = task(1L, 7L);
        var accepted = task(2L, 7L);
        for (var task : List.of(stale, accepted)) {
            task.setState("CANCELLED"); task.setCleanupRequired(false);
            when(runtime.reconcileDownloadTask(task)).thenReturn(task);
        }
        when(tasks.claimDue(anyString(), eq(20), anyInt())).thenReturn(List.of(stale, accepted));
        when(tasks.updateClaimed(stale)).thenReturn(0);
        when(tasks.updateClaimed(accepted)).thenReturn(1);
        doAnswer(invocation -> {
            assertFalse(transactions.active);
            assertEquals(3, transactions.commits);
            return null;
        }).when(recordTasks).releaseInputHolds(7L, 2L);
        recovery.recover();
        verify(recordTasks, never()).releaseInputHolds(7L, 1L);
        verify(recordTasks).releaseInputHolds(7L, 2L);
    }

    private void enable() { properties.setEnabled(true); properties.setRecordTasksEnabled(true); }

    private VideoRecordTaskDO task(Long id, Long tenant) {
        var task = new VideoRecordTaskDO();
        task.setId(id); task.setTenantId(tenant); task.setState("SUBMISSION_UNKNOWN");
        task.setClaimOwner("工作者"); task.setClaimVersion(2L);
        task.setCleanupRequired(true); task.setRecordingRequested(true);
        return task;
    }

    private static class CountingTransactions extends AbstractPlatformTransactionManager {
        private int commits;
        private boolean active;
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) { active = true; }
        @Override protected void doCommit(DefaultTransactionStatus status) { active = false; commits++; }
        @Override protected void doRollback(DefaultTransactionStatus status) { active = false; }
    }
}
