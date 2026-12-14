package com.mlr.module.iot.service.video.runtime;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.INVALID_ARGUMENT;

import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoPtzReqVO;

import java.util.Locale;

/**
 * 国标前端控制指令编码（GB/T 28181 附录 A.3.1）。
 *
 * <p>报文固定为 8 字节：A5、组合码1(0F)、地址低位(01)、指令码、数据1、数据2、数据3与地址高位、校验和；
 * 校验和为前 7 字节之和对 256 取模。各指令码与参数含义与原 WVP 保持一致，便于沿用现场已验证的设备兼容性。
 */
public final class VideoPtzCodec {

    private VideoPtzCodec() {}

    /** 方向与变倍位：右 1、左 2、下 4、上 8、放大 16、缩小 32。 */
    private static final int DIRECTION_RIGHT = 1;
    private static final int DIRECTION_LEFT = 2;
    private static final int DIRECTION_DOWN = 4;
    private static final int DIRECTION_UP = 8;
    private static final int ZOOM_IN = 16;
    private static final int ZOOM_OUT = 32;

    /**
     * 按前端控制请求生成指令。
     *
     * @param req 控制请求，command 为动作名，其余为该动作需要的参数
     * @return 16 位十六进制指令字符串
     */
    public static String encode(VideoPtzReqVO req) {
        if (req == null || req.getCommand() == null) throw exception(INVALID_ARGUMENT);
        String command = req.getCommand().trim().toUpperCase(Locale.ROOT);
        int speed = range(req.getSpeed(), 0, 255, 60);
        return switch (command) {
            case "STOP" -> code(0, 0, 0, 0);
            case "RIGHT" -> motion(DIRECTION_RIGHT, speed);
            case "LEFT" -> motion(DIRECTION_LEFT, speed);
            case "UP" -> motion(DIRECTION_UP, speed);
            case "DOWN" -> motion(DIRECTION_DOWN, speed);
            case "UP_LEFT" -> motion(DIRECTION_UP | DIRECTION_LEFT, speed);
            case "UP_RIGHT" -> motion(DIRECTION_UP | DIRECTION_RIGHT, speed);
            case "DOWN_LEFT" -> motion(DIRECTION_DOWN | DIRECTION_LEFT, speed);
            case "DOWN_RIGHT" -> motion(DIRECTION_DOWN | DIRECTION_RIGHT, speed);
            case "ZOOM_IN" -> motion(ZOOM_IN, speed);
            case "ZOOM_OUT" -> motion(ZOOM_OUT, speed);
            // 聚焦与光圈：指令码高位为 0x40，低位 1 聚焦远、2 聚焦近、4 光圈缩小、8 光圈放大。
            case "FOCUS_FAR" -> code(0x40 | 1, speed, 0, 0);
            case "FOCUS_NEAR" -> code(0x40 | 2, speed, 0, 0);
            case "IRIS_IN" -> code(0x40 | 4, 0, speed, 0);
            case "IRIS_OUT" -> code(0x40 | 8, 0, speed, 0);
            case "PRESET_SET" -> code(0x81, 0, preset(req.getPresetId()), 0);
            case "PRESET_CALL" -> code(0x82, 0, preset(req.getPresetId()), 0);
            case "PRESET_DELETE" -> code(0x83, 0, preset(req.getPresetId()), 0);
            case "TOUR_POINT_ADD" -> code(0x84, group(req.getTourId()), preset(req.getPresetId()), 0);
            case "TOUR_POINT_DELETE" -> code(0x85, group(req.getTourId()), range(req.getPresetId(), 0, 255, 0), 0);
            // 巡航速度、停留时间、扫描速度：字节6 放数值低 8 位，字节7 高 4 位放数值高 4 位（GB/T 28181 附录 A）
            case "TOUR_SPEED" -> twelveBit(0x86, group(req.getTourId()), range(req.getValue(), 1, 4095, 1));
            case "TOUR_TIME" -> twelveBit(0x87, group(req.getTourId()), range(req.getValue(), 1, 4095, 1));
            case "TOUR_START" -> code(0x88, group(req.getTourId()), 0, 0);
            // 停止巡航、停止扫描与停止运动一样使用全零指令，设备据此停止当前动作。
            case "TOUR_STOP" -> code(0, group(req.getTourId()), 0, 0);
            case "SCAN_START" -> code(0x89, group(req.getScanId()), 0, 0);
            case "SCAN_SET_LEFT" -> code(0x89, group(req.getScanId()), 1, 0);
            case "SCAN_SET_RIGHT" -> code(0x89, group(req.getScanId()), 2, 0);
            case "SCAN_SPEED" -> twelveBit(0x8A, group(req.getScanId()), range(req.getValue(), 1, 4095, 1));
            case "SCAN_STOP" -> code(0, group(req.getScanId()), 0, 0);
            // 辅助开关编号在字节5；雨刷是国标辅助开关的 1 号开关。
            case "AUX_ON" -> code(0x8C, range(req.getAuxId(), 1, 255, 1), 0, 0);
            case "AUX_OFF" -> code(0x8D, range(req.getAuxId(), 1, 255, 1), 0, 0);
            case "WIPER_ON" -> code(0x8C, 1, 0, 0);
            case "WIPER_OFF" -> code(0x8D, 1, 0, 0);
            default -> throw exception(INVALID_ARGUMENT);
        };
    }

    /** 方向与变倍：水平、垂直速度取同一速度值，变倍速度取高 4 位。 */
    private static String motion(int code, int speed) {
        int horizontal = (code & (DIRECTION_LEFT | DIRECTION_RIGHT)) != 0 ? speed : 0;
        int vertical = (code & (DIRECTION_UP | DIRECTION_DOWN)) != 0 ? speed : 0;
        int zoom = (code & (ZOOM_IN | ZOOM_OUT)) != 0 ? Math.max(1, speed / 16) : 0;
        return code(code, horizontal, vertical, zoom);
    }

    /** 12 位数值（1~4095）：低 8 位进字节6，高 4 位进字节7 的高 4 位。 */
    private static String twelveBit(int cmdCode, int group, int value) {
        return code(cmdCode, group, value & 0xFF, value >> 8);
    }

    /** 组装 8 字节指令；数据3 占高 4 位，校验和为前 7 字节之和。 */
    private static String code(int cmdCode, int data1, int data2, int data3) {
        int combined = (data3 & 0x0F) << 4;
        int checksum = (0xA5 + 0x0F + 0x01 + cmdCode + data1 + data2 + combined) % 0x100;
        return String.format(
                Locale.ROOT, "A50F01%02X%02X%02X%02X%02X", cmdCode, data1, data2, combined, checksum);
    }

    private static int preset(Integer value) {
        if (value == null || value < 1 || value > 255) throw exception(INVALID_ARGUMENT);
        return value;
    }

    private static int group(Integer value) {
        if (value == null || value < 0 || value > 255) throw exception(INVALID_ARGUMENT);
        return value;
    }

    private static int range(Integer value, int min, int max, int fallback) {
        if (value == null) return fallback;
        if (value < min || value > max) throw exception(INVALID_ARGUMENT);
        return value;
    }
}
