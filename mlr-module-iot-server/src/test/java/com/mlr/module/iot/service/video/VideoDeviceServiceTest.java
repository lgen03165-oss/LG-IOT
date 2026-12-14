package com.mlr.module.iot.service.video;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.service.video.device.VideoDeviceServiceImpl;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.mediaserver.VideoMediaServerMapper;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.controller.admin.video.device.vo.VideoDeviceSaveReqVO;
import com.mlr.module.iot.controller.admin.video.device.vo.VideoDeviceRespVO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** 视频设备租户、密钥和删除约束回归。 */
@ExtendWith(MockitoExtension.class)
class VideoDeviceServiceTest {
    @Mock VideoDeviceMapper deviceMapper;
    @Mock VideoChannelMapper channelMapper;
    @Mock VideoMediaServerMapper mediaServerMapper;
    @InjectMocks VideoDeviceServiceImpl service;
    @BeforeEach void tenant() { TenantContextHolder.setTenantId(1L); }
    @AfterEach void clear() { TenantContextHolder.clear(); }
    private VideoDeviceSaveReqVO request() {
        return new VideoDeviceSaveReqVO().setGbDeviceId("34020000001320000001").setName("测试摄像机");
    }
    private VideoDeviceDO existing() {
        VideoDeviceDO value = new VideoDeviceDO().setId(1L).setGbDeviceId("34020000001320000001").setSipPassword("保留的密码");
        value.setTenantId(1L); value.setDeleted(false); return value;
    }
    @Test void rejectsForeignDeviceWithoutMutation() {
        VideoDeviceDO value = existing(); value.setTenantId(2L);
        when(deviceMapper.selectForUpdate(1L)).thenReturn(value);
        assertThrows(ServiceException.class, () -> service.updateDevice(request().setId(1L)));
        verify(deviceMapper, never()).updateById(any(VideoDeviceDO.class));
    }
    @Test void blankPasswordDoesNotOverwriteStoredPassword() {
        when(deviceMapper.selectForUpdate(1L)).thenReturn(existing());
        service.updateDevice(request().setId(1L).setSipPassword(""));
        ArgumentCaptor<VideoDeviceDO> captor = ArgumentCaptor.forClass(VideoDeviceDO.class);
        verify(deviceMapper).updateById(captor.capture());
        assertNull(captor.getValue().getSipPassword());
        assertNull(captor.getValue().getOnline());
    }
    @Test void refusesMissingMediaParent() {
        assertThrows(ServiceException.class, () -> service.createDevice(request().setMediaServerId(9L)));
        verify(deviceMapper, never()).insert(any(VideoDeviceDO.class));
    }
    @Test void preventsDeletingReferencedDevice() {
        when(deviceMapper.selectForUpdate(1L)).thenReturn(existing());
        when(channelMapper.countByDeviceId(1L)).thenReturn(1L);
        assertThrows(ServiceException.class, () -> service.deleteDevice(1L));
        verify(deviceMapper, never()).deleteById(1L);
    }
    @Test void duplicateCodeBecomesBusinessError() {
        when(deviceMapper.insert(any(VideoDeviceDO.class))).thenThrow(new DuplicateKeyException("数据库内部信息"));
        assertThrows(ServiceException.class, () -> service.createDevice(request()));
    }
    @Test void responseAndStringNeverExposePassword() throws Exception {
        VideoDeviceRespVO response = VideoDeviceRespVO.from(existing());
        assertTrue(response.getHasPassword());
        assertThrows(NoSuchFieldException.class, () -> VideoDeviceRespVO.class.getDeclaredField("sipPassword"));
        assertFalse(existing().toString().contains("保留的密码"));
        assertFalse(request().setSipPassword("禁止输出").toString().contains("禁止输出"));
    }
}
