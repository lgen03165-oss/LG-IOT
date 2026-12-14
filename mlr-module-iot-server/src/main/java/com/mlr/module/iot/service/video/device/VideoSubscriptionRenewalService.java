package com.mlr.module.iot.service.video.device;

/** 视频后台任务的业务执行入口，通道或设备操作按其所属租户办理。 */
public interface VideoSubscriptionRenewalService {

    /** 为在线设备刷新到期订阅，按设备串行下发续订或退订。 */
    void renewSubscriptions();

}
