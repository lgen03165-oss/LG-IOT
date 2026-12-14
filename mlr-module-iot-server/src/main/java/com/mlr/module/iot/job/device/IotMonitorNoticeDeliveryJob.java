package com.mlr.module.iot.job.device;

import com.mlr.module.iot.service.monitor.IotMonitorNoticeDeliveryService;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

/** 周期触发监管通知投递，将数据库领取和远程通知交给业务服务。 */
@Component
public class IotMonitorNoticeDeliveryJob {

    @Resource
    private IotMonitorNoticeDeliveryService deliveryService;

    /** 外部通知可能等待供应商响应，使用独立调度线程以免延误设备过期判定和媒体任务。 */
    @Bean(defaultCandidate = false)
    ThreadPoolTaskScheduler monitorNoticeScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("iot-monitor-notice-");
        return scheduler;
    }

    /** 在专用线程中按配置间隔触发待投递事件处理。 */
    @Scheduled(scheduler = "monitorNoticeScheduler", fixedDelayString = "${mlr.iot.monitor-notice.delivery-delay-ms:3000}")
    public void deliverPending() {
        deliveryService.deliverPending();
    }

}
