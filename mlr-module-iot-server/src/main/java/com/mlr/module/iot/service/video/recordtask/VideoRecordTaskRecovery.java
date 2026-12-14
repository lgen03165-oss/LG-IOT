package com.mlr.module.iot.service.video.recordtask;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.module.iot.dal.mysql.video.recordtask.VideoRecordTaskMapper;
import com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskDO;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 持久录像任务恢复；外部动作必须位于认领事务之外。 */
@Service
@Slf4j
public class VideoRecordTaskRecovery {
    private static final Set<String> TERMINAL = Set.of("SUCCEEDED", "FAILED", "CANCELLED", "PARTIAL");
    private final VideoRecordTaskMapper tasks;
    private final VideoRuntimeProperties properties;
    private final VideoRuntimeService runtime;
    private final VideoRecordTaskService recordTasks;
    private final TransactionTemplate transaction;
    private final String worker = UUID.randomUUID().toString();

    public VideoRecordTaskRecovery(VideoRecordTaskMapper tasks, VideoRuntimeProperties properties,
            @Lazy VideoRuntimeService runtime, PlatformTransactionManager transactions,
            @Lazy VideoRecordTaskService recordTasks) {
        this.tasks = tasks;
        this.properties = properties;
        this.runtime = runtime;
        this.recordTasks = recordTasks;
        this.transaction = new TransactionTemplate(transactions);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(fixedDelay = 5000)
    public void recover() {
        if (!properties.isEnabled() || !properties.isRecordTasksEnabled()) return;
        final java.util.List<VideoRecordTaskDO> claimed;
        try {
            claimed = transaction.execute(status -> IotTenantUtils.executeIgnoreAndUnwrap(
                    () -> tasks.claimDue(worker, 20, properties.getRecordTaskClaimSeconds())));
        } catch (RuntimeException ex) {
            log.warn("[recover][录像任务认领失败，等待下轮恢复]");
            return;
        }
        if (claimed == null) return;
        for (var task : claimed) {
            if (task == null || task.getTenantId() == null || task.getTenantId() <= 0) {
                log.warn("[recover][录像任务缺少可信租户，保留资源等待核验]");
                continue;
            }
            try {
                VideoRuntimeActor.run(task.getTenantId(), () -> {
                    recoverClaimed(task);
                    return null;
                });
            } catch (RuntimeException ex) {
                log.warn("[recover][录像任务{}恢复或回写失败，保留台账等待接管]", task.getId());
            }
        }
    }

    private void recoverClaimed(VideoRecordTaskDO claimed) {
        var snapshot = new VideoRecordTaskDO();
        BeanUtils.copyProperties(claimed, snapshot);
        VideoRecordTaskDO result = claimed;
        if (properties.getDisabledTenants().contains(claimed.getTenantId())) {
            defer(result, com.mlr.module.iot.constants.ErrorCodeConstants.RECORD_TASK_TENANT_DISABLED);
        } else {
            try {
                result = runtime.reconcileDownloadTask(claimed);
                if (result == null || !sameClaim(snapshot, result))
                    throw new IllegalStateException(ErrorCodeConstants.VIDEO_RECORD_TASK_RECOVERY_RECOVER_CLAIMED_MESSAGE);
            } catch (RuntimeException ex) {
                BeanUtils.copyProperties(snapshot, claimed);
                result = claimed;
                defer(result, com.mlr.module.iot.constants.ErrorCodeConstants.RECORD_TASK_RECOVERY_FAILED);
            }
        }
        final var updated = result;
        Integer affected = transaction.execute(status -> tasks.updateClaimed(updated));
        // 持有权释放使用独立事务，必须先提交任务终态，避免读取旧状态或等待本轮行锁。
        if (Integer.valueOf(1).equals(affected) && updated.getState() != null
                && TERMINAL.contains(updated.getState()) && Boolean.FALSE.equals(updated.getCleanupRequired())) {
            recordTasks.releaseInputHolds(updated.getTenantId(), updated.getId());
        } else if (Integer.valueOf(0).equals(affected)) {
            log.info("[recover][录像任务{}认领已失效，未采纳本轮结果]", updated.getId());
        }
    }

    private boolean sameClaim(VideoRecordTaskDO expected, VideoRecordTaskDO actual) {
        return Objects.equals(expected.getId(), actual.getId())
                && Objects.equals(expected.getTenantId(), actual.getTenantId())
                && Objects.equals(expected.getClaimOwner(), actual.getClaimOwner())
                && Objects.equals(expected.getClaimVersion(), actual.getClaimVersion());
    }

    private void defer(VideoRecordTaskDO task, String error) {
        task.setNextAttemptAt(LocalDateTime.now().plusSeconds(30));
        task.setErrorCode(error);
    }
}
