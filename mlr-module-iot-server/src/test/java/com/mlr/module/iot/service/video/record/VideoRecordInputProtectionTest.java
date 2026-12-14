package com.mlr.module.iot.service.video.record;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.recordtask.VideoRecordTaskService;
import com.mlr.module.iot.service.video.runtime.*;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** 活动和未知任务的输入不能被人工、保留期或预算删除；此处为隔离逻辑回归。 */
@SuppressWarnings("unchecked")
class VideoRecordInputProtectionTest {
    private final VideoRecordServiceImpl service = new VideoRecordServiceImpl();
    private final VideoRecordMapper records = mock(VideoRecordMapper.class);
    private final VideoRecordTaskService tasks = mock(VideoRecordTaskService.class);
    private final VideoZlmClient media = mock(VideoZlmClient.class);
    private final VideoMediaServerService nodes = mock(VideoMediaServerService.class);
    private final VideoRuntimeProperties properties = new VideoRuntimeProperties();
    private VideoRecordDO row;

    @BeforeEach void setup() {
        TenantContextHolder.setTenantId(1L);
        properties.setRecordTasksEnabled(true); properties.setRecordBudgetGb(1);
        row = new VideoRecordDO(); row.setId(7L); row.setTenantId(1L); row.setMediaServerId(3L);
        row.setApp("rtp"); row.setStream("可信流"); row.setFileName("切片.mp4");
        row.setStartTime(LocalDateTime.now().minusDays(5)); row.setEndTime(row.getStartTime().plusSeconds(1));
        row.setCollected(false); row.setFileSize(4096L);
        var node = new VideoMediaServerDO(); node.setId(3L); node.setRecordDays(1);
        when(nodes.getMediaServer(3L)).thenReturn(node); when(nodes.getEnabledMediaServers()).thenReturn(List.of(node));
        when(records.selectById(7L)).thenReturn(row); when(records.selectForUpdate(7L)).thenReturn(row);
        when(records.selectList(any(Wrapper.class))).thenReturn(List.of(row));
        when(records.selectOldestByNode(eq(3L), anyInt())).thenReturn(List.of(row));
        when(records.sumFileSizeByNode(3L)).thenReturn(2L * 1024 * 1024 * 1024);
        when(tasks.hasHeldInput(1L, 7L)).thenReturn(true);
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        ReflectionTestUtils.setField(service, "recordMapper", records);
        ReflectionTestUtils.setField(service, "recordTasks", tasks);
        ReflectionTestUtils.setField(service, "media", media);
        ReflectionTestUtils.setField(service, "mediaServers", nodes);
        ReflectionTestUtils.setField(service, "properties", properties);
        ReflectionTestUtils.setField(service, "transactionManager", manager);
    }

    @AfterEach void clear() { TenantContextHolder.clear(); }

    @Test void manualDeleteRejectsHeldInputWithoutTouchingFile() {
        assertThrows(ServiceException.class, () -> service.delete(7L));
        verifyNoInteractions(media); verify(records, never()).deleteById(anyLong());
    }
    @Test void retentionKeepsHeldInputAndDoesNotCountItAsRemoved() {
        assertEquals(0, service.cleanupExpired(10));
        verifyNoInteractions(media); verify(records, never()).deleteById(anyLong());
    }
    @Test void capacityCleanupKeepsHeldInputAndDoesNotCountItAsRemoved() {
        assertEquals(0, service.cleanupByBudget());
        verifyNoInteractions(media); verify(records, never()).deleteById(anyLong());
    }
    @Test void disabledLedgerRetentionDoesNotQueryTaskTables() {
        properties.setRecordTasksEnabled(false);
        service.cleanupExpired(10);
        verifyNoInteractions(tasks);
        verify(records).deleteById(7L);
    }
    @Test void disabledLedgerBudgetDoesNotQueryTaskTables() {
        properties.setRecordTasksEnabled(false);
        service.cleanupByBudget();
        verifyNoInteractions(tasks);
        verify(records).deleteById(7L);
    }
    @Test void disabledLedgerDoesNotQueryNewTables() {
        properties.setRecordTasksEnabled(false);
        service.delete(7L);
        verifyNoInteractions(tasks); verify(records).deleteById(7L);
    }
}
