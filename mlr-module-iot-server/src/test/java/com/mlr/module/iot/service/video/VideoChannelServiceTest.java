package com.mlr.module.iot.service.video;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.service.video.channel.VideoChannelServiceImpl;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.organization.VideoOrganizationMapper;
import com.mlr.module.iot.dal.mysql.video.recordplan.VideoRecordPlanMapper;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.dataobject.video.organization.VideoOrganizationDO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelSaveReqVO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** 视频通道父对象归属与活动引用回归。 */
@ExtendWith(MockitoExtension.class)
class VideoChannelServiceTest {
    @Mock VideoChannelMapper channelMapper;
    @Mock VideoDeviceMapper deviceMapper;
    @Mock VideoOrganizationMapper organizationMapper;
    @Mock VideoRecordPlanMapper recordPlanMapper;
    @Mock VideoRecordMapper recordMapper;
    @InjectMocks VideoChannelServiceImpl service;
    @BeforeEach void tenant() { TenantContextHolder.setTenantId(1L); }
    @AfterEach void clear() { TenantContextHolder.clear(); }
    private VideoChannelSaveReqVO request() {
        return new VideoChannelSaveReqVO().setDeviceId(1L).setName("通道")
            .setSourceChannelId("34020000001320000002").setGbChannelId("34020000001320000002");
    }
    @Test void refusesForeignDeviceParent() {
        VideoDeviceDO device = new VideoDeviceDO().setId(1L); device.setTenantId(2L);
        when(deviceMapper.selectForUpdate(1L)).thenReturn(device);
        assertThrows(ServiceException.class, () -> service.createChannel(request()));
        verify(channelMapper, never()).insert(any(VideoChannelDO.class));
    }
    @Test void refusesDeletedDeviceParent() {
        VideoDeviceDO device = new VideoDeviceDO().setId(1L); device.setTenantId(1L); device.setDeleted(true);
        when(deviceMapper.selectForUpdate(1L)).thenReturn(device);
        assertThrows(ServiceException.class, () -> service.createChannel(request()));
    }
    @Test void refusesWrongOrganizationKind() {
        VideoDeviceDO device = new VideoDeviceDO().setId(1L); device.setTenantId(1L);
        VideoOrganizationDO organization = new VideoOrganizationDO().setId(3L).setKind("REGION");
        organization.setTenantId(1L);
        when(deviceMapper.selectForUpdate(1L)).thenReturn(device);
        when(organizationMapper.selectForUpdate(3L)).thenReturn(organization);
        assertThrows(ServiceException.class, () -> service.createChannel(request().setGroupId(3L)));
    }

    @Test
    void locksDeviceBeforeUpdatingChannelLikeDepartmentAssignment() {
        VideoDeviceDO device = new VideoDeviceDO().setId(1L);
        device.setTenantId(1L);
        VideoChannelDO channel = new VideoChannelDO().setId(2L).setDeviceId(1L);
        channel.setTenantId(1L);
        when(deviceMapper.selectForUpdate(1L)).thenReturn(device);
        when(channelMapper.selectForUpdate(2L)).thenReturn(channel);

        service.updateChannel(request().setId(2L));

        var order = inOrder(deviceMapper, channelMapper);
        order.verify(deviceMapper).selectForUpdate(1L);
        order.verify(channelMapper).selectForUpdate(2L);
        order.verify(channelMapper).updateById(any(VideoChannelDO.class));
    }
    @Test void keepsChannelWithRecordingReference() {
        VideoChannelDO channel = new VideoChannelDO().setId(1L); channel.setTenantId(1L);
        when(channelMapper.selectForUpdate(1L)).thenReturn(channel);
        when(recordMapper.countByChannelId(1L)).thenReturn(1L);
        assertThrows(ServiceException.class, () -> service.deleteChannel(1L));
        verify(channelMapper, never()).deleteById(1L);
    }
    /** 厂商码流参数沿用已存在的WVP协议，冒号不得被配置接口拒绝。 */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
        "stream:0", "stream:1", "streamnumber:0", "streamnumber:1",
        "streamprofile:0", "streamprofile:1", "streamMode:main", "streamMode:sub"
    })
    void acceptsKnownVendorStreamIdentification(String identification) {
        var configuration = new com.baomidou.mybatisplus.core.MybatisConfiguration();
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(configuration, "channel-test"), VideoChannelDO.class);
        VideoChannelDO channel = new VideoChannelDO().setId(1L);
        channel.setTenantId(1L);
        when(channelMapper.selectForUpdate(1L)).thenReturn(channel);
        assertDoesNotThrow(() -> service.updateStreamIdentification(java.util.List.of(1L), identification));
        // 更新只写码流列，不能触发目录字段的 ALWAYS 清空策略。
        verify(channelMapper).update(isNull(), argThat(wrapper ->
                wrapper instanceof com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<?> update
                        && update.getSqlSet().startsWith("stream_identification=")
                        && !update.getSqlSet().contains(",")
                        && update.getParamNameValuePairs().containsValue(identification)));
    }

    /** 码流配置不能把换行或未知属性带入信令报文。 */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
        "stream:1\r\na=sendonly", "stream:2", "unknown:1", "streamMode:MAIN"
    })
    void rejectsInvalidVendorStreamIdentification(String identification) {
        assertThrows(ServiceException.class,
                () -> service.updateStreamIdentification(java.util.List.of(1L), identification));
        verifyNoInteractions(channelMapper);
    }

}
