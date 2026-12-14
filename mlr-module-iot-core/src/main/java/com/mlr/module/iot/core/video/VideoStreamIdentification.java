package com.mlr.module.iot.core.video;

import com.mlr.module.iot.core.constants.ErrorCodeConstants;

import java.util.Set;

/** 沿用WVP已明确的厂商码流属性；格式有效不代表真实设备能力已经验证。 */
public final class VideoStreamIdentification {
    private static final Set<String> ATTRIBUTES = Set.of(
            "stream:0", "stream:1", "streamnumber:0", "streamnumber:1",
            "streamprofile:0", "streamprofile:1", "streamMode:main", "streamMode:sub");

    private VideoStreamIdentification() {}

    /** 只有已知厂商属性允许写入SDP，未知属性和换行一律拒绝。 */
    public static boolean isSdpAttribute(String value) {
        return value != null && ATTRIBUTES.contains(value);
    }

    /** 保留旧通道标识的保存兼容性，它们不会自动成为SDP属性。 */
    public static boolean isConfigurationValid(String value) {
        return value == null || value.isBlank() || isSdpAttribute(value)
                || value.matches("[A-Za-z0-9_.-]{1,50}");
    }
    /** 只沿配置所指定的厂商属性族解析，不替设备猜测参数。 */
    public static String resolve(String configured, String profile) {
        if (!Set.of("DEFAULT", "MAIN", "SUB").contains(profile))
            throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_STREAM_IDENTIFICATION_RESOLVE_MESSAGE);
        if ("DEFAULT".equals(profile)) return isSdpAttribute(configured) ? configured : null;
        if (!isSdpAttribute(configured)) throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_STREAM_IDENTIFICATION_RESOLVE_MESSAGE_2);
        String family = configured.substring(0, configured.indexOf(':'));
        String value = "streamMode".equals(family)
                ? ("MAIN".equals(profile) ? "main" : "sub")
                : ("MAIN".equals(profile) ? "0" : "1");
        return family + ":" + value;
    }

    /** 返回明确属性所代表的档位；未指定时如实保留设备默认。 */
    public static String profileOf(String attribute) {
        if (!isSdpAttribute(attribute)) return "DEFAULT";
        return attribute.endsWith(":0") || attribute.endsWith(":main") ? "MAIN" : "SUB";
    }

}
