package com.mlr.module.iot.service.video.runtime;

import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoPtzReqVO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 前端控制指令编码，逐字节对照 GB/T 28181-2016 附录 A（与 WVP PtzController 的参数排布一致）。
 *
 * <p>8 字节：A5 0F 01 | 字节4 指令码 | 字节5 | 字节6 | 字节7（高 4 位为数据高位）| 字节8 校验和（前 7 字节之和取低 8 位）。
 */
class VideoPtzCodecTest {

    private static String encode(String command, Integer tourId, Integer scanId, Integer auxId, Integer presetId, Integer value) {
        VideoPtzReqVO req = new VideoPtzReqVO();
        req.setCommand(command);
        req.setTourId(tourId);
        req.setScanId(scanId);
        req.setAuxId(auxId);
        req.setPresetId(presetId);
        req.setValue(value);
        return VideoPtzCodec.encode(req);
    }

    /** 巡航速度：字节5 巡航组号，字节6 数值低 8 位，字节7 高 4 位放数值高 4 位；不需要预置位号。 */
    @Test
    void tourSpeedCarriesTwelveBitValueAcrossByte6AndByte7() {
        // 300 = 0x12C → 字节6 0x2C，字节7 0x10
        assertEquals("A50F0186012C1078", encode("TOUR_SPEED", 1, null, null, null, 300));
    }

    @Test
    void tourTimeUsesSameLayoutAsTourSpeed() {
        assertEquals("A50F0187010A0047", encode("TOUR_TIME", 1, null, null, null, 10));
    }

    /** 扫描速度：字节5 扫描组号，数值排布同巡航速度；最大值 4095 不能被截成低 4 位。 */
    @Test
    void scanSpeedCarriesTwelveBitValue() {
        assertEquals("A50F018A02FFF030", encode("SCAN_SPEED", null, 2, null, null, 4095));
    }

    /** 辅助开关：开关编号在字节5（此前错放在字节6，设备按 0 号开关处理）。 */
    @Test
    void auxSwitchNumberGoesToByte5() {
        assertEquals("A50F018C03000044", encode("AUX_ON", null, null, 3, null, null));
        assertEquals("A50F018D03000045", encode("AUX_OFF", null, null, 3, null, null));
    }

    /** 雨刷是 1 号辅助开关。 */
    @Test
    void wiperIsAuxSwitchOne() {
        assertEquals("A50F018C01000042", encode("WIPER_ON", null, null, null, null, null));
        assertEquals("A50F018D01000043", encode("WIPER_OFF", null, null, null, null, null));
    }

    /** 对照组：预置位本来就对（字节6 放预置位号），改动不能波及。 */
    @Test
    void presetLayoutUnchanged() {
        assertEquals("A50F01810005003B", encode("PRESET_SET", null, null, null, 5, null));
        assertEquals("A50F01840105003F", encode("TOUR_POINT_ADD", 1, null, null, 5, null));
    }
}
