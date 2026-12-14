package com.mlr.module.iot.service.video.platform;

/** 视频后台任务的业务执行入口，通道或设备操作按其所属租户办理。 */
public interface VideoPlatformKeepaliveService {

    /** 按上级平台配置续注册和保活，失联后重新注册。 */
    void maintainPlatforms();

}
