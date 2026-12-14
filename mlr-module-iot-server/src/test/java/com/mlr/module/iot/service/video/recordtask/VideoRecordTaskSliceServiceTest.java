package com.mlr.module.iot.service.video.recordtask;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.dataobject.video.recordtask.*;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.dal.mysql.video.recordtask.*;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** 迟到及重复切片按持久完整来源归属；隔离验证不替代真实数据库原子性回归。 */
@SuppressWarnings("unchecked")
class VideoRecordTaskSliceServiceTest {
    private final VideoRecordTaskMapper tasks = mock(VideoRecordTaskMapper.class);
    private final VideoRecordTaskFileMapper files = mock(VideoRecordTaskFileMapper.class);
    private final VideoRecordMapper records = mock(VideoRecordMapper.class);
    private final VideoMediaServerService nodes = mock(VideoMediaServerService.class);
    private VideoRecordTaskSliceService service;
    private VideoRecordTaskDO source;
    private VideoRecordDO indexed;
    private VideoRecordTaskFileDO linked;
    private com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties properties;

    @BeforeEach void setup() {
        TenantContextHolder.setTenantId(99L);
        source = new VideoRecordTaskDO(); source.setId(10L); source.setTenantId(1L); source.setChannelId(2L);
        source.setMediaServerId(3L); source.setKind("DEVICE_DOWNLOAD"); source.setApp("rtp");
        source.setStream("设备_通道_task_generation1"); source.setGeneration("generation1");
        source.setState("FINALIZING"); source.setCleanupRequired(false);
        when(tasks.selectForUpdate(1L, 10L)).thenReturn(source);
        var node = new VideoMediaServerDO(); node.setId(3L); node.setRecordPath("/opt/media/www/record");
        when(nodes.getMediaServer(3L)).thenReturn(node);
        when(records.selectOne(any(Wrapper.class))).thenAnswer(call -> indexed);
        when(records.insert(any(VideoRecordDO.class))).thenAnswer(call -> {
            assertEquals(1L, TenantContextHolder.getTenantId());
            indexed = call.getArgument(0); indexed.setId(7L); return 1;
        });
        when(files.selectByIdentity(eq(1L), eq(10L), eq(3L), eq("MEDIA_RECORD"), anyString(), anyString()))
                .thenAnswer(call -> linked);
        when(files.insert(any(VideoRecordTaskFileDO.class))).thenAnswer(call -> { linked = call.getArgument(0); return 1; });
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        properties = new com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties();
        properties.setRecordTasksEnabled(true);
        service = new VideoRecordTaskSliceService(tasks, files, records, nodes, manager, properties);
    }
    @AfterEach void clear() { TenantContextHolder.clear(); }

    @Test void disabledCaptureRejectsBeforeAnyDatabaseOrMediaAccess() {
        properties.setRecordTasksEnabled(false);
        assertThrows(ServiceException.class, () -> service.capture(source, payload()));
        verifyNoInteractions(tasks, files, records, nodes);
    }
    @Test void sliceUsesPersistedTenantAndKeepsSubsecondDurationWithoutCompletingTask() {
        assertEquals(7L, service.capture(source, payload()));
        assertEquals(625L, indexed.getDurationMs()); assertEquals(1L, indexed.getTenantId());
        assertEquals(10L, indexed.getExtra().get("_record_task_id"));
        assertEquals("FINALIZING", source.getState()); assertNull(linked.getVerifiedAt());
        assertNull(linked.getContentDigest()); assertTrue(linked.getHeld());
        assertEquals(99L, TenantContextHolder.getTenantId());
    }
    @Test void duplicateSliceReturnsOriginalIndexAndDoesNotAddAnotherLink() {
        assertEquals(7L, service.capture(source, payload()));
        assertEquals(7L, service.capture(source, payload()));
        verify(records, times(1)).insert(any(VideoRecordDO.class));
        verify(files, times(1)).insert(any(VideoRecordTaskFileDO.class));
    }
    @Test void wrongApplicationOrOutsideRootCannotCreateIndex() {
        var wrong = payload(); wrong.put("app", "任意应用");
        assertThrows(ServiceException.class, () -> service.capture(source, wrong));
        var outside = payload(); outside.put("file_path", "/etc/切片.mp4");
        assertThrows(ServiceException.class, () -> service.capture(source, outside));
        verify(records, never()).insert(any(VideoRecordDO.class));
    }
    @Test void lateSliceCannotTurnFailedTaskIntoSuccessOrKeepReleasedInputHeld() {
        source.setState("FAILED"); source.setCleanupRequired(false);
        assertEquals(7L, service.capture(source, payload()));
        assertEquals("FAILED", source.getState()); assertFalse(linked.getHeld());
        verify(tasks, never()).updateById(any(VideoRecordTaskDO.class));
    }
    private Map<String,Object> payload() {
        var payload = new LinkedHashMap<String,Object>();
        payload.put("app", "rtp"); payload.put("stream", source.getStream());
        payload.put("file_path", "/opt/media/www/record/rtp/" + source.getStream() + "/2026-10-08/切片.mp4");
        payload.put("file_name", "切片.mp4"); payload.put("file_size", 4096L);
        payload.put("start_time", 1700000000L); payload.put("time_len", new BigDecimal("0.625"));
        return payload;
    }
}
