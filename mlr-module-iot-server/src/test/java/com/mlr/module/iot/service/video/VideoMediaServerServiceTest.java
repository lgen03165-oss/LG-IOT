package com.mlr.module.iot.service.video;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerServiceImpl;
import com.mlr.module.iot.dal.mysql.video.mediaserver.VideoMediaServerMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerSaveReqVO;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerRespVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.LocalDateTime;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** 媒体节点引用、密钥及端口范围回归。 */
@ExtendWith(MockitoExtension.class)
class VideoMediaServerServiceTest {
    @Mock VideoMediaServerMapper mediaServerMapper;
    @Mock VideoDeviceMapper deviceMapper;
    @Mock VideoRecordMapper recordMapper;
    @InjectMocks VideoMediaServerServiceImpl service;
    @BeforeEach void tenant() { TenantContextHolder.setTenantId(1L); }
    @AfterEach void clear() { TenantContextHolder.clear(); }
    /** 媒体节点是平台共享资源，没有租户列；删除前的引用检查跨租户统计。 */
    private VideoMediaServerDO existing() {
        return new VideoMediaServerDO().setId(1L).setSecret("不能泄漏");
    }
    private VideoMediaServerSaveReqVO request() {
        return new VideoMediaServerSaveReqVO().setNodeCode("node-a").setName("节点").setApiHost("127.0.0.1").setStreamHost("127.0.0.1");
    }
    @Test void preservesBlankSecret() {
        when(mediaServerMapper.selectForUpdate(1L)).thenReturn(existing());
        service.updateMediaServer(request().setId(1L).setSecret(""));
        ArgumentCaptor<VideoMediaServerDO> captor = ArgumentCaptor.forClass(VideoMediaServerDO.class);
        verify(mediaServerMapper).updateById(captor.capture());
        assertNull(captor.getValue().getSecret());
    }
    @Test void rejectsReversedPortRange() {
        assertThrows(ServiceException.class, () -> service.createMediaServer(request().setRtpPortRange("20000-10000")));
        verify(mediaServerMapper, never()).insert(any(VideoMediaServerDO.class));
    }
    @Test void rejectsDeletingNodeReferencedByDevice() {
        when(mediaServerMapper.selectForUpdate(1L)).thenReturn(existing());
        when(deviceMapper.countByMediaServerId(1L)).thenReturn(1L);
        assertThrows(ServiceException.class, () -> service.deleteMediaServer(1L));
    }
    @Test void rejectsDeletingNodeReferencedByRecording() {
        when(mediaServerMapper.selectForUpdate(1L)).thenReturn(existing());
        when(recordMapper.countByMediaServerId(1L)).thenReturn(1L);
        assertThrows(ServiceException.class, () -> service.deleteMediaServer(1L));
    }
    @Test
    void expiredHeartbeatUpdateUsesObservedHeartbeat() {
        var builder = new MapperBuilderAssistant(new MybatisConfiguration(), "video-media-server-test");
        builder.setCurrentNamespace("video.media.server.test");
        TableInfoHelper.initTableInfo(builder, VideoMediaServerDO.class);
        var observedHeartbeat = LocalDateTime.of(2000, 1, 1, 0, 0);
        var refreshed = existing().setOnline(true).setLastHeartbeatTime(observedHeartbeat);
        var missing = new VideoMediaServerDO().setId(2L).setOnline(true);
        when(mediaServerMapper.selectOnlineExpired(any())).thenReturn(List.of(refreshed, missing));
        when(mediaServerMapper.update(isNull(), any())).thenReturn(0, 1);

        assertEquals(List.of(2L), service.markExpiredOffline(3, 30));

        ArgumentCaptor<LambdaUpdateWrapper<VideoMediaServerDO>> updates = ArgumentCaptor.captor();
        verify(mediaServerMapper, times(2)).update(isNull(), updates.capture());
        var refreshedUpdate = updates.getAllValues().getFirst();
        assertTrue(refreshedUpdate.getSqlSegment().contains("last_heartbeat_time ="));
        assertTrue(refreshedUpdate.getParamNameValuePairs().containsValue(observedHeartbeat));
        assertTrue(updates.getAllValues().getLast().getSqlSegment().contains("last_heartbeat_time IS NULL"));
    }

    @Test void responseAndStringExcludeSecret() {
        assertTrue(VideoMediaServerRespVO.from(existing()).getHasSecret());
        assertThrows(NoSuchFieldException.class, () -> VideoMediaServerRespVO.class.getDeclaredField("secret"));
        assertFalse(existing().toString().contains("不能泄漏"));
        assertFalse(request().setSecret("不能泄漏").toString().contains("不能泄漏"));
    }
}
