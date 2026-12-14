package com.mlr.module.iot.service.video.snapshot;

/** 视频后台任务的业务执行入口，通道或设备操作按其所属租户办理。 */
public interface VideoSnapshotMaintenanceService {

    /** 按封面刷新间隔为活跃预览截图，并清理超时告警。 */
    void refreshSnapshots();

}
