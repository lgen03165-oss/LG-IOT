package com.mlr.module.iot.job.video;

import com.mlr.module.iot.service.video.alarm.VideoAlarmService;
import com.mlr.module.iot.service.video.position.VideoMobilePositionService;
import com.mlr.module.iot.service.video.record.VideoRecordService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 录像、告警与位置的保留期清理。
 *
 * <p>录像按各媒体节点配置的保留天数清理，收藏的录像不清；告警按两级配置、位置按平台设置清理。
 * 多实例部署时用同一把跨实例锁，避免重复删除。文件删除失败时保留索引，下一轮重试。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class VideoRecordCleanupJob {

    private final VideoRuntimeProperties properties;
    private final VideoRuntimeStore store;
    private final VideoRecordService records;
    private final VideoAlarmService alarms;
    private final VideoMobilePositionService positions;

    /** 容量预算巡检比保留期清理更频繁：录像把磁盘写满是当天就会出事的问题。 */
    @Scheduled(fixedDelay = 600_000)
    public void budget() {
        if (!properties.isEnabled()) return;
        try {
            int removed = records.cleanupByBudget();
            if (removed > 0) log.info("[budget][按容量预算淘汰{}条录像]", removed);
        } catch (RuntimeException ex) {
            log.warn("[budget][容量预算淘汰失败]", ex);
        }
    }

    @Scheduled(cron = "0 15 3 * * ?")
    public void execute() {
        if (!properties.isEnabled()) return;
        try {
            store.locked(
                    "video-retention-cleanup",
                    () -> {
                        // 告警与媒体清理独立，单个任务失败不能阻塞另一项。租户可独立指定期限。
                        try {
                            int alarmCount = alarms.cleanup(properties.getAlarmKeepDays(), 10000);
                            if (alarmCount > 0) log.info("[execute][清理过期告警 {} 条]", alarmCount);
                        } catch (RuntimeException ex) {
                            log.warn("[execute][告警保留期清理失败]", ex);
                        }
                        int removed = records.cleanupExpired(properties.getRecordCleanupBatch());
                        if (removed > 0) log.info("[execute][清理过期录像 {} 条]", removed);
                        if (properties.getPositionKeepDays() > 0) {
                            LocalDateTime deadline =
                                    LocalDateTime.now().minusDays(properties.getPositionKeepDays());
                            int positionCount = positions.cleanup(deadline, 10000);
                            if (positionCount > 0)
                                log.info("[execute][清理过期位置轨迹 {} 条]", positionCount);
                        }
                        return null;
                    });
        } catch (RuntimeException ex) {
            log.warn("[execute][保留期清理失败]");
        }
    }
}
