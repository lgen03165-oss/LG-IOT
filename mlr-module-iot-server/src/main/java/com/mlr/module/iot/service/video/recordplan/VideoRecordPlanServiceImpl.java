package com.mlr.module.iot.service.video.recordplan;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import jakarta.annotation.Resource;
import java.util.*;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;
import com.mlr.module.iot.controller.admin.video.recordplan.vo.*;
import com.mlr.module.iot.dal.dataobject.video.recordplan.*;
import com.mlr.module.iot.dal.mysql.video.recordplan.*;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;

/** 视频录像计划与时段整体保存，锁计划行后检查时段重叠。 */
@Service
@Validated
public class VideoRecordPlanServiceImpl implements VideoRecordPlanService {
    @Resource private VideoRecordPlanMapper planMapper;
    @Resource private VideoRecordPlanSlotMapper slotMapper;
    @Resource private VideoChannelMapper channelMapper;
    private void requireTenant() {
        if (TenantContextHolder.getTenantId() == null) throw exception(INVALID_ARGUMENT);
    }
    private VideoRecordPlanDO lock(Long id) {
        requireTenant();
        VideoRecordPlanDO row = id == null ? null : planMapper.selectForUpdate(id);
        if (row == null || Boolean.TRUE.equals(row.getDeleted()) || !Objects.equals(row.getTenantId(), TenantContextHolder.getRequiredTenantId())) throw exception(RECORD_PLAN_NOT_EXISTS);
        return row;
    }
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int link(VideoRecordPlanLinkReqVO req) {
        requireTenant();
        if (req == null) throw exception(INVALID_ARGUMENT);
        // 整体操作：全部关联或全部解除，都要先确认计划存在且属于本租户。
        if (req.getAllLink() != null) {
            VideoRecordPlanDO plan = lock(req.getPlanId());
            return Boolean.TRUE.equals(req.getAllLink())
                    ? channelMapper.updateRecordPlanForAll(plan.getId())
                    : channelMapper.clearRecordPlan(plan.getId());
        }
        // 计划留空表示解除这批通道的关联，此时不需要校验计划。
        if (req.getPlanId() != null) lock(req.getPlanId());
        List<Long> channelIds = new ArrayList<>();
        if (req.getChannelIds() != null && !req.getChannelIds().isEmpty()) {
            channelIds.addAll(req.getChannelIds());
        } else if (req.getDeviceIds() != null && !req.getDeviceIds().isEmpty()) {
            if (req.getDeviceIds().size() > 2000) throw exception(INVALID_ARGUMENT);
            if (req.getPlanId() != null) return channelMapper.assignDevicePlan(req.getDeviceIds(), req.getPlanId());
            channelIds.addAll(channelMapper.selectIdsByDeviceIds(req.getDeviceIds()));
        } else {
            throw exception(INVALID_ARGUMENT);
        }
        if (channelIds.isEmpty()) return 0;
        if (channelIds.size() > 2000) throw exception(INVALID_ARGUMENT);
        return channelMapper.updateRecordPlan(channelIds, req.getPlanId());
    }

    @Override
    public PageResult<com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO> channelPage(
            Long planId, Boolean hasLink,
            com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelPageReqVO req) {
        VideoRecordPlanDO plan = lock(planId);
        if (Boolean.TRUE.equals(hasLink)) {
            req.setRecordPlanId(plan.getId());
            req.setRecordPlanUnassigned(null);
        } else if (Boolean.FALSE.equals(hasLink)) {
            // 与 WVP 一致：未关联指的是没有关联任何计划，不是「没关联到这个计划」。
            req.setRecordPlanId(null);
            req.setRecordPlanUnassigned(true);
        }
        return channelMapper.selectPage(req);
    }

    /** 停用时可保存草稿，启用时至少一个时段才有可执行的任务。 */
    private void validatePlan(VideoRecordPlanSaveReqVO req) {
        validateSlots(req.getSlots());
        if (Boolean.TRUE.equals(req.getEnabled()) && req.getSlots().isEmpty()) {
            throw exception(INVALID_ARGUMENT);
        }
    }

    /** 校验半开区间，允许前段结束恰好等于后段开始。 */
    void validateSlots(List<VideoRecordPlanSlotSaveReqVO> slots) {
        if (slots == null || slots.size() > 336) throw exception(INVALID_ARGUMENT);
        List<VideoRecordPlanSlotSaveReqVO> sorted = new ArrayList<>(slots);
        for (VideoRecordPlanSlotSaveReqVO slot : sorted) {
            if (slot == null || slot.getWeekDay() == null || slot.getStartMinute() == null || slot.getEndMinute() == null ||
                    slot.getWeekDay() < 1 || slot.getWeekDay() > 7 || slot.getStartMinute() < 0 || slot.getEndMinute() > 1440 ||
                    slot.getStartMinute() >= slot.getEndMinute()) throw exception(INVALID_ARGUMENT);
        }
        sorted.sort(Comparator.comparing(VideoRecordPlanSlotSaveReqVO::getWeekDay)
                .thenComparing(VideoRecordPlanSlotSaveReqVO::getStartMinute));
        for (int i = 1; i < sorted.size(); i++) {
            VideoRecordPlanSlotSaveReqVO previous = sorted.get(i - 1), current = sorted.get(i);
            if (previous.getWeekDay().equals(current.getWeekDay()) && previous.getEndMinute() > current.getStartMinute())
                throw exception(SLOT_OVERLAP);
        }
    }
    private void saveSlots(Long planId, List<VideoRecordPlanSlotSaveReqVO> slots) {
        for (VideoRecordPlanSlotSaveReqVO slot : slots) {
            VideoRecordPlanSlotDO row = BeanUtils.toBean(slot, VideoRecordPlanSlotDO.class);
            row.setTenantId(TenantContextHolder.getRequiredTenantId()); row.setPlanId(planId); slotMapper.insert(row);
        }
    }
    @Override @Transactional(rollbackFor = Exception.class)
    public Long create(VideoRecordPlanSaveReqVO req) {
        requireTenant();
        validatePlan(req);
        VideoRecordPlanDO row = BeanUtils.toBean(req, VideoRecordPlanDO.class); row.setId(null); row.setTenantId(TenantContextHolder.getRequiredTenantId());
        planMapper.insert(row); saveSlots(row.getId(), req.getSlots()); return row.getId();
    }
    @Override @Transactional(rollbackFor = Exception.class)
    public void update(VideoRecordPlanSaveReqVO req) {
        lock(req.getId());
        validatePlan(req);
        planMapper.updateById(BeanUtils.toBean(req, VideoRecordPlanDO.class));
        slotMapper.deleteByPlanId(req.getId()); saveSlots(req.getId(), req.getSlots());
    }
    @Override @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        lock(id);
        if (channelMapper.countByRecordPlanId(id) > 0) throw exception(RECORD_PLAN_IN_USE);
        slotMapper.deleteByPlanId(id); planMapper.deleteById(id);
    }
    @Override public VideoRecordPlanDO get(Long id) {
        requireTenant(); VideoRecordPlanDO row = planMapper.selectById(id);
        if (row == null || Boolean.TRUE.equals(row.getDeleted()) || !Objects.equals(row.getTenantId(), TenantContextHolder.getRequiredTenantId())) throw exception(RECORD_PLAN_NOT_EXISTS); return row;
    }
    @Override public VideoRecordPlanRespVO detail(Long id) {
        VideoRecordPlanRespVO result = BeanUtils.toBean(get(id), VideoRecordPlanRespVO.class);
        result.setSlots(BeanUtils.toBean(slotMapper.selectByPlanId(id), VideoRecordPlanSlotSaveReqVO.class)); return result;
    }
    @Override public PageResult<VideoRecordPlanDO> page(VideoRecordPlanPageReqVO req) {
        requireTenant(); return planMapper.selectPage(req);
    }
    @Override public List<VideoRecordPlanDO> simpleList() {
        requireTenant(); return planMapper.selectList(new com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX<VideoRecordPlanDO>().eq(VideoRecordPlanDO::getTenantId, TenantContextHolder.getRequiredTenantId()));
    }
}
