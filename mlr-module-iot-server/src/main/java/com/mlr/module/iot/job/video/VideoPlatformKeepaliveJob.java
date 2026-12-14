package com.mlr.module.iot.job.video;

import com.mlr.module.iot.service.video.platform.VideoPlatformKeepaliveService;
import jakarta.annotation.Resource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 周期触发视频维护，具体规则及数据读取由业务服务处理。 */
@Component
public class VideoPlatformKeepaliveJob {

    @Resource
    private VideoPlatformKeepaliveService service;

    /** 按上级平台配置续注册和保活，失联后重新注册。 */
    @Scheduled(fixedDelay = 10000)
    public void execute() {
        service.maintainPlatforms();
    }

}
