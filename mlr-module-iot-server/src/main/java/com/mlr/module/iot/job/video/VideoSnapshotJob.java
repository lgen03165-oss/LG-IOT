package com.mlr.module.iot.job.video;

import com.mlr.module.iot.service.video.snapshot.VideoSnapshotMaintenanceService;
import jakarta.annotation.Resource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 周期触发视频维护，具体规则及数据读取由业务服务处理。 */
@Component
public class VideoSnapshotJob {

    @Resource
    private VideoSnapshotMaintenanceService service;

    /** 按封面刷新间隔为活跃预览截图，并清理超时告警。 */
    @Scheduled(fixedDelay = 30_000)
    public void execute() {
        service.refreshSnapshots();
    }

}
