package com.mlr.module.iot.job.video;

import com.mlr.module.iot.service.video.device.VideoSubscriptionRenewalService;
import jakarta.annotation.Resource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 周期触发视频维护，具体规则及数据读取由业务服务处理。 */
@Component
public class VideoSubscriptionJob {

    @Resource
    private VideoSubscriptionRenewalService service;

    /** 为在线设备刷新到期订阅，按设备串行下发续订或退订。 */
    @Scheduled(fixedDelay = 10000)
    public void execute() {
        service.renewSubscriptions();
    }

}
