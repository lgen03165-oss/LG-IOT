package com.mlr.module.iot.service.video.organization;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.module.iot.controller.admin.video.organization.vo.*;
import com.mlr.module.iot.dal.dataobject.video.organization.VideoOrganizationDO;
import com.mlr.module.iot.dal.mysql.video.organization.VideoOrganizationMapper;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.baomidou.mybatisplus.annotation.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 组织关系变更回归：环、类型、租户缺失与移到根。 */
@ExtendWith(MockitoExtension.class)
class VideoOrganizationServiceImplTest {
    @InjectMocks private VideoOrganizationServiceImpl service;
    @Mock private VideoOrganizationMapper organizationMapper;
    @Mock private VideoChannelMapper channelMapper;
    @BeforeEach void setup() { TenantContextHolder.setTenantId(10L); }
    @AfterEach void clear() { TenantContextHolder.clear(); }
    private VideoOrganizationDO row(long id, Long parent) {
        VideoOrganizationDO d = new VideoOrganizationDO(); d.setTenantId(10L); d.setId(id); d.setParentId(parent); d.setKind("GROUP"); return d;
    }
    private VideoOrganizationSaveReqVO req(long id, Long parent) {
        VideoOrganizationSaveReqVO v = new VideoOrganizationSaveReqVO(); v.setId(id); v.setParentId(parent); v.setKind("GROUP"); v.setCode("g1"); v.setName("分组"); v.setSort(0); return v;
    }
    @Test void rejectsSelfCycleBeforeWrite() {
        when(organizationMapper.selectForUpdate(1L)).thenReturn(row(1L,null));
        assertThrows(ServiceException.class, () -> service.update(req(1,1L)));
        verify(organizationMapper, never()).updateById(any(VideoOrganizationDO.class));
    }
    @Test void rejectsDescendantCycle() {
        when(organizationMapper.selectForUpdate(1L)).thenReturn(row(1L,null));
        when(organizationMapper.selectForUpdate(2L)).thenReturn(row(2L,1L));
        assertThrows(ServiceException.class, () -> service.update(req(1,2L)));
        verify(organizationMapper, never()).updateById(any(VideoOrganizationDO.class));
    }
    @Test void movesToRootAndRetainsExplicitNullUpdate() throws Exception {
        when(organizationMapper.selectForUpdate(1L)).thenReturn(row(1L,2L));
        service.update(req(1,null));
        ArgumentCaptor<VideoOrganizationDO> cap = ArgumentCaptor.forClass(VideoOrganizationDO.class);
        verify(organizationMapper).updateById(cap.capture()); assertNull(cap.getValue().getParentId());
        assertEquals(FieldStrategy.ALWAYS,VideoOrganizationDO.class.getDeclaredField("parentId").getAnnotation(TableField.class).updateStrategy());
        InOrder order=inOrder(organizationMapper); order.verify(organizationMapper).lockTenantTree(); order.verify(organizationMapper).selectForUpdate(1L);
    }
    @Test void rejectsMissingOrOtherTenantParent() {
        assertThrows(ServiceException.class, () -> service.create(req(0,99L)));
        verify(organizationMapper,never()).insert(any(VideoOrganizationDO.class));
    }
    @Test void refusesDeleteWithChannelReferences() {
        when(organizationMapper.selectForUpdate(1L)).thenReturn(row(1L,null));
        when(channelMapper.countByOrganizationId(1L)).thenReturn(1L);
        assertThrows(ServiceException.class, () -> service.delete(1L));
        verify(organizationMapper,never()).deleteById(anyLong());
    }
    @Test void refusesUnexpectedOtherTenantRecord() {
        VideoOrganizationDO other = row(1L, null); other.setTenantId(20L);
        when(organizationMapper.selectById(1L)).thenReturn(other);
        assertThrows(ServiceException.class, () -> service.get(1L));
    }
    @Test void refusesMissingTenantContext() {
        TenantContextHolder.clear(); assertThrows(ServiceException.class, () -> service.get(1L));
        verifyNoInteractions(organizationMapper);
    }
}
