package com.mlr.protocol.w610;

import com.mlr.module.iot.protocol.sdk.ProtocolFrame;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 在线会话和离线试解析共同使用的拆帧与寄存器解码器。 */
final class W610FrameDecoder {

    private static final int MAX_BUFFER = 4096;
    // 新连接最多跳过上一帧残留，界限随已授权的读取长度变化。
    private final int expectedFunction;
    private final int registerStart;
    private final int registerCount;
    private static final byte[] HEARTBEAT = "JRW610HEART".getBytes(StandardCharsets.US_ASCII);
    private static final String[] NAMES = {"totalWeight", "monthWeight", "dayWeight", "shiftWeight",
            "batchWeight", "setWeight", "instantFlow", "instantSpeed", "currentLoad", "controlOutput"};

    private final boolean resyncOnConnect;
    private int startupSkippedBytes;
    private boolean frameAligned;
    private long crcErrors;

    long crcErrors() {
        return crcErrors;
    }
    private byte[] buffered = new byte[0];

    W610FrameDecoder(boolean resyncOnConnect, int function, int start, int count) {
        this.expectedFunction = function;
        this.registerStart = start;
        this.registerCount = count;
        this.resyncOnConnect = resyncOnConnect;
    }

    static void validateSlave(int slave) {
        if (slave < 1 || slave > 247) {
            throw new IllegalArgumentException("从站地址必须在 1 至 247 之间");
        }
    }

    byte[] buildReadRequest(int slave) {
        // 驱动构造时已限制为只读功能码，起始地址使用大端序。
        byte[] request = {(byte) slave, (byte) expectedFunction, (byte) (registerStart >>> 8),
                (byte) registerStart, 0, (byte) registerCount, 0, 0};
        int crc = crc16(request, request.length - 2);
        request[6] = (byte) crc;
        request[7] = (byte) (crc >>> 8);
        return request;
    }

    List<ProtocolFrame> accept(byte[] chunk) {
        if (chunk == null || chunk.length > MAX_BUFFER - buffered.length) {
            throw new IllegalArgumentException("接收缓存超限");
        }
        byte[] data = Arrays.copyOf(buffered, buffered.length + chunk.length);
        System.arraycopy(chunk, 0, data, buffered.length, chunk.length);
        int offset = 0;
        List<ProtocolFrame> frames = new ArrayList<>();
        while (offset + 1 < data.length) {
            int remaining = data.length - offset;
            // 从站 74 的首字节也是 J，必须检查第二字节以区分心跳和 RTU。
            if (data[offset] == HEARTBEAT[0] && data[offset + 1] == HEARTBEAT[1]) {
                verifyHeartbeat(data, offset, remaining);
                if (remaining < HEARTBEAT.length) {
                    break;
                }
                offset += HEARTBEAT.length;
                // 心跳没有设备标识，不产生遥测应答。
                continue;
            }
            int frameOffset = offset;
            if ((data[offset] & 255) == 214 && (data[offset + 1] & 255) == 9) {
                frameOffset += 2;
                remaining -= 2;
                if (remaining < 2) {
                    break;
                }
            }
            int address = data[frameOffset] & 255;
            int function = data[frameOffset + 1] & 255;
            if (address < 1 || address > 247 || (function != expectedFunction && function != (expectedFunction | 128))) {
                skipStartupByte("不是受支持的 RTU 读应答");
                offset++;
                continue;
            }
            if (function == expectedFunction) {
                if (remaining < 3) {
                    break;
                }
                if ((data[frameOffset + 2] & 255) != registerCount * 2) {
                    skipStartupByte("应答长度与所选寄存器范围不符");
                    offset++;
                    continue;
                }
            }
            int length = function != expectedFunction ? 5 : 5 + 2 * registerCount;
            if (remaining < length) {
                break;
            }
            byte[] frame = Arrays.copyOfRange(data, frameOffset, frameOffset + length);
            int receivedCrc = (frame[length - 2] & 255) | ((frame[length - 1] & 255) << 8);
            if (crc16(frame, length - 2) != receivedCrc) {
                crcErrors++;
                skipStartupByte("CRC 校验失败");
                offset++;
                continue;
            }
            frameAligned = true;
            offset = frameOffset + length;
            frames.add(new ProtocolFrame(address, function, parseProperties(frame, function),
                    HexFormat.of().formatHex(frame), function != expectedFunction ? frame[2] & 255 : null,
                    function == expectedFunction ? Arrays.copyOfRange(frame, 3, length - 2) : new byte[0]));
        }
        buffered = Arrays.copyOfRange(data, offset, data.length);
        return frames;
    }

    boolean hasBufferedData() {
        return buffered.length != 0;
    }

    void clear() {
        buffered = new byte[0];
    }

    private void skipStartupByte(String error) {
        if (!resyncOnConnect || frameAligned || startupSkippedBytes >= 6 + 2 * registerCount) {
            throw new IllegalArgumentException(error);
        }
        startupSkippedBytes++;
    }

    private static void verifyHeartbeat(byte[] data, int offset, int remaining) {
        int compared = Math.min(remaining, HEARTBEAT.length);
        for (int index = 0; index < compared; index++) {
            if (data[offset + index] != HEARTBEAT[index]) {
                throw new IllegalArgumentException("未知心跳帧");
            }
        }
    }

    private Map<String, BigDecimal> parseProperties(byte[] frame, int function) {
        // 固定皮带秤内置属性仅适用于原始读取布局，其余布局全部使用产品点位。
        if (function != 4 || registerStart != 0 || registerCount != 20) {
            return Map.of();
        }
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        for (int index = 0; index < NAMES.length; index++) {
            int start = 3 + index * 4;
            long raw = 0;
            // W610 累计量为无符号 32 位数，按寄存器顺序读取并保留十进制定标。
            for (int byteIndex = 0; byteIndex < 4; byteIndex++) {
                raw = (raw << 8) | (frame[start + byteIndex] & 255L);
            }
            int scale = index < 6 || index == 7 ? 3 : index == 6 ? 1 : 2;
            values.put(NAMES[index], BigDecimal.valueOf(raw, scale));
            if (index < 6) {
                values.put(NAMES[index] + "Ton", BigDecimal.valueOf(raw, 6));
            }
        }
        return values;
    }

    private static int crc16(byte[] data, int length) {
        int crc = 0xFFFF;
        for (int index = 0; index < length; index++) {
            crc ^= data[index] & 255;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0xA001 : crc >>> 1;
            }
        }
        return crc;
    }

    /** 仅完整匹配当前从站、只读功能码和字节数的帧头才算半帧。心跳、异常帧和残尾均不补读。 */
    boolean hasPartialRead(int slave) {
        if (expectedFunction != 3 && expectedFunction != 4) {
            return false;
        }
        int start = buffered.length >= 2 && (buffered[0] & 255) == 214 && buffered[1] == 9 ? 2 : 0;
        int length = buffered.length - start;
        return length >= 3 && length < registerCount * 2 + 5
                && (buffered[start] & 255) == slave && (buffered[start + 1] & 255) == expectedFunction
                && (buffered[start + 2] & 255) == registerCount * 2;
    }
}
