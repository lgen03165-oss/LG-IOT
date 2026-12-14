package com.mlr.module.iot.service.video.runtime;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** 启用运行态超时回收；能力关闭时调度方法不触碰外部服务。 */
@Configuration
@EnableScheduling
public class VideoRuntimeConfiguration {

    /** 巡检和会话回收串行运行，未指定调度器的任务继续使用 Spring Boot 的默认调度器。 */
    @Bean(defaultCandidate = false)
    public ThreadPoolTaskScheduler videoRuntimeScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("iot-video-runtime-");
        return scheduler;
    }
}
