package com.mlr.module.iot.enums.video;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 国标编码字典。
 *
 * <p>GB/T 28181 的 20 位编码结构：中心编码 8 位 + 行业编码 2 位 + 类型编码 3 位 + 网络标识 1 位 + 序号 6 位。
 * 这里只收录平台建档时要用到的三类字典，取值来自 GB/T 28181 附录 D。
 */
public final class VideoGbCodeConstants {

    private VideoGbCodeConstants() {}

    /** 行业编码：编码第 9~10 位。 */
    public static final Map<String, String> INDUSTRY = industry();

    /** 设备类型编码：编码第 11~13 位。 */
    public static final Map<String, String> DEVICE_TYPE = deviceType();

    /** 网络标识：编码第 14 位。 */
    public static final Map<String, String> NETWORK = network();

    private static Map<String, String> industry() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("00", "空缺");
        values.put("01", "现场接入");
        values.put("02", "卡口");
        values.put("03", "监所");
        values.put("04", "金融");
        values.put("05", "文物保护");
        values.put("06", "交通");
        values.put("07", "教育");
        values.put("08", "医疗");
        values.put("09", "水利");
        values.put("10", "电力");
        values.put("11", "石化");
        values.put("12", "煤炭");
        values.put("13", "冶金");
        values.put("14", "商业");
        values.put("15", "旅游");
        values.put("16", "住宅小区");
        values.put("17", "楼宇");
        values.put("18", "企业");
        values.put("19", "其他");
        return Map.copyOf(values);
    }

    private static Map<String, String> deviceType() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("111", "DVR");
        values.put("112", "视频服务器");
        values.put("113", "NVR");
        values.put("114", "网络摄像机");
        values.put("115", "编码器");
        values.put("116", "解码器");
        values.put("117", "报警控制器");
        values.put("118", "网络报警设备");
        values.put("119", "显示设备");
        values.put("121", "SIP 服务器");
        values.put("131", "报警输入");
        values.put("132", "视频通道");
        values.put("133", "音频输入");
        values.put("134", "报警输出");
        values.put("135", "音频输出");
        values.put("136", "移动传输");
        values.put("200", "业务分组根");
        values.put("215", "业务分组");
        values.put("216", "虚拟组织");
        return Map.copyOf(values);
    }

    private static Map<String, String> network() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("0", "公安网");
        values.put("1", "政务网");
        values.put("2", "内部专网");
        values.put("3", "公网");
        values.put("4", "社会资源接入网");
        return Map.copyOf(values);
    }
}
