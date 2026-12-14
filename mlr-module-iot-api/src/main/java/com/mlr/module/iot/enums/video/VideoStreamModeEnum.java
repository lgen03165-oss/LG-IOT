package com.mlr.module.iot.enums.video;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
/** 视频配置枚举值，持久化与接口使用 value。 */
@Getter
@RequiredArgsConstructor
public enum VideoStreamModeEnum {
    UDP("UDP"),
    TCP_PASSIVE("TCP-PASSIVE"),
    TCP_ACTIVE("TCP-ACTIVE");
    private final String value;
    /** 判断接口值是否为已定义配置。 */
    public static boolean contains(String value) {
        for (VideoStreamModeEnum item : values()) if (item.value.equals(value)) return true;
        return false;
    }
}
