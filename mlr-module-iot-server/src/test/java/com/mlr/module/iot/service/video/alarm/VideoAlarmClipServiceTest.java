package com.mlr.module.iot.service.video.alarm;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmPlaybackRespVO;
import com.mlr.module.iot.controller.admin.video.record.vo.VideoTimelineClipRespVO;
import com.mlr.module.iot.service.video.record.VideoRecordFileAccessService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 外部编号不能越过告警的时间与通道约束。 */
class VideoAlarmClipServiceTest {
    @Test
    void rejectUnrelatedFileBeforeIssuingTicket() {
        var service = new VideoAlarmClipService();
        var alarms = mock(VideoAlarmService.class);
        var files = mock(VideoRecordFileAccessService.class);
        ReflectionTestUtils.setField(service, "alarms", alarms);
        ReflectionTestUtils.setField(service, "files", files);
        var result = new VideoAlarmPlaybackRespVO();
        var time = LocalDateTime.parse("2026-12-12T23:59:59.650");
        result.setRecords(List.of(new VideoTimelineClipRespVO(8L, time, time.plusSeconds(30))));
        when(alarms.playback(1L)).thenReturn(result);
        assertThrows(ServiceException.class, () -> service.clip(1L, 9L));
        verifyNoInteractions(files);
        assertEquals("10.350", VideoAlarmClipService.seconds(time, time.plusSeconds(11).withNano(0)));
    }
}
