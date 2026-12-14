package com.mlr.module.iot.job.video;

import com.mlr.module.iot.service.video.recordplan.VideoRecordPlanExecutionService;
import jakarta.annotation.Resource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 周期触发视频维护，具体规则及数据读取由业务服务处理。 */
@Component
public class VideoRecordPlanJob {

    @Resource
    private VideoRecordPlanExecutionService service;

    /** 按当前时间启动或结束计划录像，并释放失效计划的通道持有权。 */
    @Scheduled(cron = "5 * * * * ?")
    public void execute() {
        service.reconcileRecordings();
    }

}
