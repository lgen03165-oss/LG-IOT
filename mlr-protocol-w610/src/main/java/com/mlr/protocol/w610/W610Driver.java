package com.mlr.protocol.w610;

import com.mlr.module.iot.protocol.sdk.ProtocolDecodeResult;
import com.mlr.module.iot.protocol.sdk.ProtocolDriver;
import com.mlr.module.iot.protocol.sdk.ProtocolSession;

import java.util.HexFormat;

/** W610 TCP 透传 Modbus RTU 只读驱动，兼容现场包头和心跳。 */
public final class W610Driver implements ProtocolDriver {

    public static final String DRIVER_KEY = "w610-rtu";
    public static final String VERSION = "1.2.0";
    public static final String PARSER_VERSION = "w610-rtu-v4";

    private final int function;
    private final int start;
    private final int count;

    /** 默认保持现场皮带秤原有读法。 */
    public W610Driver() {
        this(4, 0, 20);
    }

    private W610Driver(int function, int start, int count) {
        if ((function != 3 && function != 4) || count < 1 || count > 125 || start < 0 || start > 65536 - count) {
            throw new IllegalArgumentException("只允许 03 或 04 连续读取 1 至 125 个有效寄存器");
        }
        this.function = function;
        this.start = start;
        this.count = count;
    }

    @Override
    public ProtocolDriver withReadWindow(int function, int start, int count) {
        return new W610Driver(function, start, count);
    }

    @Override
    public int registerStart() {
        return start;
    }

    @Override
    public String getDriverKey() {
        return DRIVER_KEY;
    }

    @Override
    public String getVersion() {
        return VERSION;
    }

    @Override
    public String getParserVersion() {
        return PARSER_VERSION;
    }

    @Override
    public ProtocolSession openSession(int slave, boolean resyncOnConnect) {
        W610FrameDecoder.validateSlave(slave);
        return new W610RtuSession(resyncOnConnect, function, start, count);
    }

    @Override
    public ProtocolDecodeResult decode(byte[] payload) {
        if (payload == null || payload.length == 0) {
            throw new IllegalArgumentException("试解析需要完整的非空报文");
        }
        W610FrameDecoder decoder = new W610FrameDecoder(false, function, start, count);
        var frames = decoder.accept(payload);
        if (decoder.hasBufferedData()) {
            throw new IllegalArgumentException("试解析报文包含未接收完整的帧");
        }
        return new ProtocolDecodeResult(HexFormat.of().formatHex(payload), frames);
    }

    @Override
    public int registerCount() {
        return count;
    }

    @Override
    public String exceptionEvent() {
        return "w610ReadException";
    }
}
