package com.mlr.module.iot.service.video.record;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/** 录像完成回调的毫秒时长回归，避免短切片被截成零时长。 */
@SuppressWarnings("unchecked")
class VideoRecordServiceImplTest {
    private VideoRecordServiceImpl service;
    private VideoRecordMapper records;

    @BeforeEach
    void setUp() {
        service = new VideoRecordServiceImpl();
        records = mock(VideoRecordMapper.class);
        var nodes = mock(VideoMediaServerService.class);
        var devices = mock(VideoDeviceMapper.class);
        var channels = mock(VideoChannelMapper.class);
        var node = new VideoMediaServerDO();
        node.setId(30L);
        var device = new VideoDeviceDO();
        device.setId(20L);
        var channel = new VideoChannelDO();
        channel.setId(10L);
        channel.setTenantId(1L);
        when(nodes.getMediaServerByNodeCode("节点一")).thenReturn(node);
        when(devices.selectOne(any(Wrapper.class))).thenReturn(device);
        when(channels.selectOne(any(Wrapper.class))).thenReturn(channel);
        ReflectionTestUtils.setField(service, "recordMapper", records);
        ReflectionTestUtils.setField(service, "mediaServers", nodes);
        ReflectionTestUtils.setField(service, "deviceMapper", devices);
        ReflectionTestUtils.setField(service, "channelMapper", channels);
    }

    @Test
    void disabledLedgerNormalMediaCallbackUsesOnlyExistingRecordIndex() {
        var properties = new com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties();
        properties.setRecordTasksEnabled(false);
        var tasks = mock(com.mlr.module.iot.service.video.recordtask.VideoRecordTaskService.class);
        var slices = mock(com.mlr.module.iot.service.video.recordtask.VideoRecordTaskSliceService.class);
        ReflectionTestUtils.setField(service, "properties", properties);
        ReflectionTestUtils.setField(service, "recordTasks", tasks);
        ReflectionTestUtils.setField(service, "taskSlices", slices);
        service.recordFromHook("节点一", payload(new BigDecimal("0.625")));
        verify(records).insert(any(VideoRecordDO.class));
        verifyNoInteractions(tasks, slices);
    }

    @Test
    void disabledLedgerDownloadCallbackCannotFallBackToGuessedTenant() {
        var properties = new com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties();
        properties.setRecordTasksEnabled(false);
        var tasks = mock(com.mlr.module.iot.service.video.recordtask.VideoRecordTaskService.class);
        var slices = mock(com.mlr.module.iot.service.video.recordtask.VideoRecordTaskSliceService.class);
        ReflectionTestUtils.setField(service, "properties", properties);
        ReflectionTestUtils.setField(service, "recordTasks", tasks);
        ReflectionTestUtils.setField(service, "taskSlices", slices);
        var callback = payload(new BigDecimal("0.625")); callback.put("stream", "设备_通道_task_generation");
        assertThrows(ServiceException.class, () -> service.recordFromHook("节点一", callback));
        verifyNoInteractions(tasks, slices, records);
    }

    @Test
    void subsecondSliceKeepsItsUsableDuration() {
        assertDuration(new BigDecimal("0.625"), 625L);
    }

    @Test
    void decimalDurationAndEndTimeUseTheSameMilliseconds() {
        assertDuration(new BigDecimal("12.345"), 12345L);
    }

    @Test
    void invalidOrOverflowingDurationCannotCreateCompletedFileIndex() {
        for (Object value : new Object[] {null, -1, 0, Double.NaN,
                Double.POSITIVE_INFINITY, Long.MAX_VALUE, "12"}) {
            assertThrows(ServiceException.class, () -> service.recordFromHook("节点一", payload(value)));
        }
        verifyNoInteractions(records);
    }

    private void assertDuration(Number seconds, long expected) {
        service.recordFromHook("节点一", payload(seconds));
        var captor = ArgumentCaptor.forClass(VideoRecordDO.class);
        verify(records).insert(captor.capture());
        var row = captor.getValue();
        assertEquals(expected, row.getDurationMs());
        assertEquals(expected, ChronoUnit.MILLIS.between(row.getStartTime(), row.getEndTime()));
        assertEquals(1L, row.getTenantId());
    }

    private Map<String, Object> payload(Object seconds) {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("app", "rtp");
        payload.put("stream", "设备_通道");
        payload.put("start_time", 1700000000L);
        payload.put("time_len", seconds);
        payload.put("file_name", "切片.mp4");
        payload.put("file_path", "/opt/media/www/record/切片.mp4");
        payload.put("file_size", 4096L);
        return payload;
    }
}
