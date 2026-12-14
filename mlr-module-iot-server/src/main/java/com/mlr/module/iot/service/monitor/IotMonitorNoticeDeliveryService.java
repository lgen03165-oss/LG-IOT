package com.mlr.module.iot.service.monitor;

/** 后台监管通知投递服务，在领取事务结束后调用 System。 */
public interface IotMonitorNoticeDeliveryService {

    /** 批量领取待投递事件，并按已送达、已跳过或可重试结果写回原记录。 */
    void deliverPending();

}
