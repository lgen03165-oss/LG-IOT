package com.mlr.module.iot.service.video.recordplan;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.module.iot.controller.admin.video.recordplan.vo.*;
import com.mlr.module.iot.dal.dataobject.video.recordplan.*;
import com.mlr.module.iot.dal.mysql.video.recordplan.*;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 录像计划分钟半开区间与整体替换事务边界回归。 */
@ExtendWith(MockitoExtension.class)
class VideoRecordPlanServiceImplTest {
    @InjectMocks private VideoRecordPlanServiceImpl service;
    @Mock private VideoRecordPlanMapper planMapper;
    @Mock private VideoRecordPlanSlotMapper slotMapper;
    @Mock private VideoChannelMapper channelMapper;
    @BeforeEach void setup() { TenantContextHolder.setTenantId(10L); }
    @AfterEach void clear() { TenantContextHolder.clear(); }
    /** 已启用计划不能静默保存为空，避免误清原有录像安排。 */
    @Test
    void enabledPlanRequiresSlots() {
        assertThrows(ServiceException.class, () -> service.create(req(List.of())));
        verifyNoInteractions(planMapper, slotMapper);
    }

    private VideoRecordPlanDO plan() { VideoRecordPlanDO row = new VideoRecordPlanDO(); row.setTenantId(10L); return row; }
    private VideoRecordPlanSlotSaveReqVO slot(int day,int begin,int end) {
        VideoRecordPlanSlotSaveReqVO v=new VideoRecordPlanSlotSaveReqVO();v.setWeekDay(day);v.setStartMinute(begin);v.setEndMinute(end);return v;
    }
    private VideoRecordPlanSaveReqVO req(List<VideoRecordPlanSlotSaveReqVO> slots) {
        VideoRecordPlanSaveReqVO v=new VideoRecordPlanSaveReqVO();v.setId(1L);v.setName("全天录像");v.setEnabled(true);v.setSnapshotEnabled(false);v.setSlots(slots);return v;
    }
    /**
     * 整场统一关联：几百个通道逐个勾选不现实，前端「全部关联」就是走这条。
     */
    @Test void linkAllAppliesPlanToEveryChannel() {
        VideoRecordPlanDO row = plan(); row.setId(5L);
        when(planMapper.selectForUpdate(5L)).thenReturn(row);
        when(channelMapper.updateRecordPlanForAll(5L)).thenReturn(128);

        VideoRecordPlanLinkReqVO req = new VideoRecordPlanLinkReqVO();
        req.setPlanId(5L); req.setAllLink(true);

        assertEquals(128, service.link(req));
        verify(channelMapper).updateRecordPlanForAll(5L);
        verify(channelMapper, never()).clearRecordPlan(anyLong());
    }

    /** 整体解除只动这个计划下的通道，别的计划不受影响。 */
    @Test void linkAllFalseClearsOnlyThisPlan() {
        VideoRecordPlanDO row = plan(); row.setId(5L);
        when(planMapper.selectForUpdate(5L)).thenReturn(row);
        when(channelMapper.clearRecordPlan(5L)).thenReturn(30);

        VideoRecordPlanLinkReqVO req = new VideoRecordPlanLinkReqVO();
        req.setPlanId(5L); req.setAllLink(false);

        assertEquals(30, service.link(req));
        verify(channelMapper).clearRecordPlan(5L);
        verify(channelMapper, never()).updateRecordPlanForAll(anyLong());
    }

    /** 按设备关联：取该设备下全部通道，运维按设备配比按通道配常见得多。 */
    @Test void linkByDeviceExpandsToItsChannels() {
        VideoRecordPlanDO row = plan(); row.setId(5L);
        when(planMapper.selectForUpdate(5L)).thenReturn(row);
        when(channelMapper.assignDevicePlan(List.of(2L), 5L)).thenReturn(2);

        VideoRecordPlanLinkReqVO req = new VideoRecordPlanLinkReqVO();
        req.setPlanId(5L); req.setDeviceIds(List.of(2L));

        assertEquals(2, service.link(req));
        verify(channelMapper).assignDevicePlan(List.of(2L), 5L);
    }

    /** 计划留空表示解除这批通道的关联，此时不该去锁一个不存在的计划。 */
    @Test void linkWithoutPlanUnlinksGivenChannels() {
        when(channelMapper.updateRecordPlan(List.of(11L), null)).thenReturn(1);

        VideoRecordPlanLinkReqVO req = new VideoRecordPlanLinkReqVO();
        req.setChannelIds(List.of(11L));

        assertEquals(1, service.link(req));
        verifyNoInteractions(planMapper);
    }

    /** 别的租户的计划一律拒绝，不能借关联接口改到别人的通道。 */
    @Test void linkRefusesOtherTenantPlan() {
        VideoRecordPlanDO other = plan(); other.setId(5L); other.setTenantId(20L);
        when(planMapper.selectForUpdate(5L)).thenReturn(other);

        VideoRecordPlanLinkReqVO req = new VideoRecordPlanLinkReqVO();
        req.setPlanId(5L); req.setChannelIds(List.of(11L));

        assertThrows(ServiceException.class, () -> service.link(req));
        verify(channelMapper, never()).updateRecordPlan(any(), any());
    }

    /** 既没给通道也没给设备时直接拒绝，不能变成「全量关联」。 */
    @Test void linkWithoutTargetIsRejected() {
        VideoRecordPlanDO row = plan(); row.setId(5L);
        when(planMapper.selectForUpdate(5L)).thenReturn(row);

        VideoRecordPlanLinkReqVO req = new VideoRecordPlanLinkReqVO();
        req.setPlanId(5L);

        assertThrows(ServiceException.class, () -> service.link(req));
        verify(channelMapper, never()).updateRecordPlanForAll(anyLong());
        verify(channelMapper, never()).updateRecordPlan(any(), any());
    }

    /**
     * 挑通道时「未关联」指的是没关联任何计划，不是「没关联到这个计划」。
     *
     * <p>照搬 WVP 的口径：关联到别的计划的通道不该出现在候选里，否则一勾就把别的计划抢走了。
     */
    @Test void channelPageUnlinkedMeansNoPlanAtAll() {
        VideoRecordPlanDO row = plan(); row.setId(5L);
        when(planMapper.selectForUpdate(5L)).thenReturn(row);
        var req = new com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelPageReqVO();

        service.channelPage(5L, false, req);

        assertNull(req.getRecordPlanId());
        assertEquals(Boolean.TRUE, req.getRecordPlanUnassigned());
    }

    /** 已关联只看这个计划下的通道。 */
    @Test void channelPageLinkedFiltersByThisPlan() {
        VideoRecordPlanDO row = plan(); row.setId(5L);
        when(planMapper.selectForUpdate(5L)).thenReturn(row);
        var req = new com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelPageReqVO();

        service.channelPage(5L, true, req);

        assertEquals(5L, req.getRecordPlanId());
        assertNull(req.getRecordPlanUnassigned());
    }

    @Test void refusesUnexpectedOtherTenantPlan() {
        VideoRecordPlanDO other = plan(); other.setTenantId(20L);
        when(planMapper.selectForUpdate(1L)).thenReturn(other);
        assertThrows(ServiceException.class, () -> service.update(req(List.of())));
        verifyNoInteractions(slotMapper);
    }
    @Test void allowsTouchingIntervalsAndFullDay() {
        assertDoesNotThrow(() -> service.validateSlots(List.of(slot(1,0,60),slot(1,60,1440),slot(7,0,1440))));
    }
    @Test void rejectsOverlapDuplicatesAndInvalidBoundaries() {
        assertThrows(ServiceException.class,()->service.validateSlots(List.of(slot(1,0,61),slot(1,60,100))));
        assertThrows(ServiceException.class,()->service.validateSlots(List.of(slot(1,0,60),slot(1,0,60))));
        assertThrows(ServiceException.class,()->service.validateSlots(List.of(slot(0,0,60))));
        assertThrows(ServiceException.class,()->service.validateSlots(List.of(slot(1,1440,1440))));
    }
    @Test void rejectsInvalidUpdateBeforeDeletingExistingSlots() {
        when(planMapper.selectForUpdate(1L)).thenReturn(plan());
        assertThrows(ServiceException.class,()->service.update(req(List.of(slot(1,0,100),slot(1,90,200)))));
        verifyNoInteractions(slotMapper);
    }
    @Test void replacesSlotsAfterParentLock() {
        when(planMapper.selectForUpdate(1L)).thenReturn(plan());
        service.update(req(List.of(slot(1,0,60),slot(1,60,1440))));
        InOrder order=inOrder(planMapper,slotMapper);order.verify(planMapper).selectForUpdate(1L);
        order.verify(planMapper).updateById(any(VideoRecordPlanDO.class));order.verify(slotMapper).deleteByPlanId(1L);
        verify(slotMapper,times(2)).insert(any(VideoRecordPlanSlotDO.class));
    }
    @Test void refusesDeleteWhenBoundToChannel() {
        when(planMapper.selectForUpdate(1L)).thenReturn(plan());when(channelMapper.countByRecordPlanId(1L)).thenReturn(1L);
        assertThrows(ServiceException.class,()->service.delete(1L));verifyNoInteractions(slotMapper);
    }
}
