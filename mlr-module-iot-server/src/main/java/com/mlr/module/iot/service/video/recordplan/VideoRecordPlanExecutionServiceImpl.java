package com.mlr.module.iot.service.video.recordplan;

import com.mlr.framework.datapermission.core.annotation.DataPermission;
import com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRule;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.recordplan.VideoRecordPlanDO;
import com.mlr.module.iot.dal.dataobject.video.recordplan.VideoRecordPlanSlotDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.recordplan.VideoRecordPlanMapper;
import com.mlr.module.iot.dal.mysql.video.recordplan.VideoRecordPlanSlotMapper;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;

import lombok.extern.slf4j.Slf4j;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 录像计划执行。
 *
 * <p>每分钟判断哪些通道当前应处于录像时段：应录的确保有流并开启录像，不应录的停止录像；
 * 计划拉起的流在录像期间不受“无人观看自动停流”影响，否则计划时段内会录不到东西。
 *
 * <p>时段为半开区间 [start, end)，周一为 1、周日为 7；多实例部署时用计划级跨实例锁串行化。
 */
@Service
@Validated
@Slf4j
public class VideoRecordPlanExecutionServiceImpl implements VideoRecordPlanExecutionService {

    @Resource
    private VideoRuntimeProperties properties;
    @Resource
    private VideoRuntimeService runtime;
    @Resource
    private VideoRuntimeStore store;
    @Resource
    private VideoRecordPlanMapper plans;
    @Resource
    private VideoRecordPlanSlotMapper slots;
    @Resource
    private VideoChannelMapper channels;

    @Override
    // 仅内部定时入口按已保存的计划或设备配置执行。系统身份没有部门，逐项恢复原租户后仍受租户隔离。
    @DataPermission(excludeRules = DeptDataPermissionRule.class)
    public void reconcileRecordings() {
        if (!properties.isEnabled()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        int weekDay = now.getDayOfWeek().getValue();
        int minute = now.getHour() * 60 + now.getMinute();
        Set<String> required = new HashSet<>();
        boolean authoritative = true;
        List<VideoRecordPlanDO> enabled = !properties.isRecordPlanEnabled() ? List.of() :
                IotTenantUtils.executeIgnoreAndUnwrap(
                        () ->
                                plans.selectList(
                                        new LambdaQueryWrapperX<VideoRecordPlanDO>()
                                                .eq(VideoRecordPlanDO::getEnabled, true)));
        for (VideoRecordPlanDO plan : enabled) {
            try {
                store.locked(
                        "record-plan:" + plan.getId(),
                        () -> {
                            VideoRuntimeActor.run(
                                    plan.getTenantId(),
                                    () -> {
                                        apply(plan, weekDay, minute, required);
                                        return null;
                                    });
                            return null;
                        });
            } catch (RuntimeException ex) {
                authoritative = false;
                log.warn("[execute][录像计划{}执行失败]", plan.getId());
            }
        }
        // 权威查询失败时不推断计划已撤销，留到下一轮重试。
        if (!authoritative) {
            return;
        }
        Set<String> reconciled = new HashSet<>();
        for (VideoOperation operation : store.operations()) {
            String key = operation.getTenantId() + ":" + operation.getChannelId();
            if (operation.terminal() || !operation.isPlanRecording() || operation.getChannelId() == null
                    || required.contains(key) || !reconciled.add(key)) continue;
            try {
                VideoRuntimeActor.run(operation.getTenantId(), () -> {
                    runtime.stopPlanRecording(new VideoChannelDO().setId(operation.getChannelId()));
                    return null;
                });
            } catch (RuntimeException ex) {
                log.warn("[execute][通道{}旧计划持有权释放失败]", operation.getChannelId());
            }
        }
    }

    /** 对单个计划：命中时段就录，未命中就停。 */
    private void apply(VideoRecordPlanDO plan, int weekDay, int minute, Set<String> required) {
        boolean active = false;
        for (VideoRecordPlanSlotDO slot : slots.selectByPlanId(plan.getId())) {
            if (slot.getWeekDay() != null
                    && slot.getWeekDay() == weekDay
                    && slot.getStartMinute() <= minute
                    && slot.getEndMinute() > minute) {
                active = true;
                break;
            }
        }
        List<VideoChannelDO> bound =
                channels.selectList(
                        new LambdaQueryWrapperX<VideoChannelDO>()
                                .eq(VideoChannelDO::getTenantId, plan.getTenantId())
                                .eq(VideoChannelDO::getRecordPlanId, plan.getId()));
        Set<Long> handled = new HashSet<>();
        for (VideoChannelDO channel : bound) {
            if (!handled.add(channel.getId())) {
                continue;
            }
            if (active) {
                required.add(plan.getTenantId() + ":" + channel.getId());
            }
            try {
                if (active) {
                    runtime.startPlanRecording(channel);
                } else {
                    runtime.stopPlanRecording(channel);
                }
            } catch (RuntimeException ex) {
                log.warn(
                        "[apply][通道{}按计划{}{}失败]",
                        channel.getId(),
                        plan.getId(),
                        active ? "开启录像" : "停止录像");
            }
        }
    }
}
