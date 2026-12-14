package com.mlr.module.iot.enums.notice;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 监管通知档案类型。仅由这些常量选择表名和目标的既有操作权限。 */
@Getter
@RequiredArgsConstructor
public enum MonitorNoticeTarget {
    DEVICE("iot_device", "iot:device"),
    VIDEO_DEVICE("iot_video_device", "iot:video-device"),
    VIDEO_CHANNEL("iot_video_channel", "iot:video-channel");

    private final String table;
    private final String permission;

    /** 供管理接口按实际目标类型声明操作权限。 */
    public String permission(String action) {
        return permission + ":" + action;
    }
}
