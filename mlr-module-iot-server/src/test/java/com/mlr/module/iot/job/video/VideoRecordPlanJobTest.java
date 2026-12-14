package com.mlr.module.iot.job.video;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.recordplan.VideoRecordPlanMapper;
import com.mlr.module.iot.dal.mysql.video.recordplan.VideoRecordPlanSlotMapper;
import com.mlr.module.iot.service.video.runtime.*;
import com.mlr.module.iot.service.video.recordplan.VideoRecordPlanExecutionServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import com.mlr.module.iot.dal.dataobject.video.recordplan.*;
import java.time.LocalDateTime;
import java.util.function.Supplier;
import java.util.List;

/** 计划禁用、删除和通道解绑后的旧持有权回归。 */
class VideoRecordPlanJobTest {
    @Test
    void absentEnabledPlanReleasesPreviouslyHeldChannel() {
        checkStaleHolder(false, false);
    }

    @Test
    void unboundChannelReleasesPreviouslyHeldChannel() {
        checkStaleHolder(true, false);
    }

    @Test
    void activeBoundPlanKeepsHolder() {
        checkStaleHolder(true, true);
    }

    private void checkStaleHolder(boolean enabledButUnbound, boolean bound) {
        VideoRuntimeProperties properties = new VideoRuntimeProperties();
        properties.setEnabled(true);
        properties.setRecordPlanEnabled(true);
        VideoRuntimeService runtime = mock(VideoRuntimeService.class);
        VideoRuntimeStore store = mock(VideoRuntimeStore.class);
        VideoRecordPlanMapper plans = mock(VideoRecordPlanMapper.class);
        VideoRecordPlanSlotMapper slots = mock(VideoRecordPlanSlotMapper.class);
        VideoChannelMapper channels = mock(VideoChannelMapper.class);
        VideoOperation operation = new VideoOperation();
        operation.setId("旧计划会话");
        operation.setTenantId(1L);
        operation.setChannelId(3L);
        operation.setKind(VideoOperation.Kind.PREVIEW);
        operation.setState(VideoOperation.State.READY);
        operation.setPlanRecording(true);
        if (enabledButUnbound) {
            VideoRecordPlanDO plan = new VideoRecordPlanDO().setId(9L).setEnabled(true);
            plan.setTenantId(1L);
            LocalDateTime now = LocalDateTime.now();
            when(plans.selectList(any())).thenReturn(List.of(plan));
            when(slots.selectByPlanId(9L)).thenReturn(List.of(new VideoRecordPlanSlotDO()
                    .setWeekDay(now.getDayOfWeek().getValue()).setStartMinute(0).setEndMinute(1440)));
            when(channels.selectList(any())).thenReturn(bound ? List.of(new VideoChannelDO().setId(3L)) : List.of());
            when(store.locked(anyString(), any())).thenAnswer(invocation ->
                    ((Supplier<?>) invocation.getArgument(1)).get());
        } else {
            when(plans.selectList(any())).thenReturn(List.of());
        }
        when(store.operations()).thenReturn(List.of(operation));
        var service = new VideoRecordPlanExecutionServiceImpl();
        ReflectionTestUtils.setField(service, "properties", properties);
        ReflectionTestUtils.setField(service, "runtime", runtime);
        ReflectionTestUtils.setField(service, "store", store);
        ReflectionTestUtils.setField(service, "plans", plans);
        ReflectionTestUtils.setField(service, "slots", slots);
        ReflectionTestUtils.setField(service, "channels", channels);
        var job = new VideoRecordPlanJob();
        ReflectionTestUtils.setField(job, "service", service);
        job.execute();
        if (bound) {
            verify(runtime).startPlanRecording(argThat(channel -> channel.getId().equals(3L)));
            verify(runtime, never()).stopPlanRecording(any(VideoChannelDO.class));
        } else {
            verify(runtime).stopPlanRecording(argThat(channel -> channel.getId().equals(3L)));
            verify(runtime, never()).startPlanRecording(any(VideoChannelDO.class));
        }
    }
}
