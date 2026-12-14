package com.mlr.module.iot.service.video.broadcast;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.module.iot.service.video.runtime.*;
import com.mlr.module.iot.service.video.source.VideoStreamSourceService;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import java.util.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class VideoTalkServiceTest {
    @Test void failedSessionStillOwnsSharedSpeakerUntilDeviceCleanupConfirmed() {
        TenantContextHolder.setTenantId(124L);
        try {
            var props = new VideoRuntimeProperties(); props.getMobileTalkVerifiedResources().putAll(Map.of(3L,"same-speaker",4L,"same-speaker"));
            var store = mock(VideoRuntimeStore.class); var runtime = mock(VideoRuntimeService.class);
            when(store.locked(anyString(), any())).thenAnswer(invocation -> ((Supplier<?>)invocation.getArgument(1)).get());
            var previous = new VideoOperation().setTenantId(124L).setChannelId(4L).setKind(VideoOperation.Kind.TALK)
                    .setState(VideoOperation.State.FAILED).setCleanupRequired(true);
            when(store.operations()).thenReturn(List.of(previous));
            var service = new VideoTalkService(props, store, runtime, mock(VideoStreamSourceService.class), mock(VideoMediaServerService.class), mock(VideoZlmClient.class));
            assertThrows(ServiceException.class, () -> service.start(3L));
            verify(runtime, never()).talk(any());
            previous.setCleanupRequired(false);
            service.start(3L);
            verify(runtime).talk(argThat(req -> Objects.equals(req.getChannelId(),3L)));
        } finally { TenantContextHolder.clear(); }
    }
}
