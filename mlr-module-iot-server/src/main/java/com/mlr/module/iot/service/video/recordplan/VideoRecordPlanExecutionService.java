package com.mlr.module.iot.service.video.recordplan;

/** 视频后台任务的业务执行入口，通道或设备操作按其所属租户办理。 */
public interface VideoRecordPlanExecutionService {

    /** 按当前时间启动或结束计划录像，并释放失效计划的通道持有权。 */
    void reconcileRecordings();

}
