package com.mlr.module.iot.service.video.position;

import com.mlr.module.iot.dal.dataobject.video.position.VideoMobilePositionDO;
import com.mlr.module.iot.dal.mysql.video.position.VideoMobilePositionMapper;
import com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoEventPublisher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 区分匹配查询与主动上报的轨迹来源，不用数据库替身冒充实机应答。 */
class VideoMobilePositionServiceTest {
    private final VideoMobilePositionMapper mapper = mock(VideoMobilePositionMapper.class);
    private final VideoMobilePositionServiceImpl service = new VideoMobilePositionServiceImpl();

    VideoMobilePositionServiceTest() {
        ReflectionTestUtils.setField(service, "positionMapper", mapper);
        ReflectionTestUtils.setField(service, "platformRuntime", mock(VideoPlatformRuntimeService.class));
        ReflectionTestUtils.setField(service, "events", mock(VideoEventPublisher.class));
    }

    @Test
    void queryAndNotifySourcesCannotBeReplacedByPayloadFields() {
        var payload = Map.of("Longitude", "116.30", "Latitude", "39.98", "source", "QUERY");
        service.recordQueryPosition(2L, null, "channel", payload);
        service.recordDevicePosition(2L, null, "channel", payload);
        var capture = ArgumentCaptor.forClass(VideoMobilePositionDO.class);
        verify(mapper, times(2)).insert(capture.capture());
        assertEquals("QUERY", capture.getAllValues().get(0).getSource());
        assertEquals("NOTIFY", capture.getAllValues().get(1).getSource());
    }

    @Test
    void invalidQueryCoordinatesNeverCreatePosition() {
        assertNull(service.recordQueryPosition(2L, null, "channel", Map.of("Longitude", "181", "Latitude", "39")));
        assertNull(service.recordQueryPosition(2L, null, "channel", Map.of("Longitude", "116")));
        verifyNoInteractions(mapper);
    }
}
