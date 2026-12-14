package com.mlr.protocol.w610;

import com.mlr.module.iot.protocol.sdk.ProtocolReading;
import com.mlr.module.iot.protocol.sdk.ProtocolSession;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 将同一 TCP 连接的 RTU 应答与在途轮询关联，过期或损坏后须由设备重新连接。 */
final class W610RtuSession implements ProtocolSession {

    private final W610FrameDecoder decoder;
    private int pendingSlave;
    private String pending;
    private long deadline;
    private boolean closed;

    W610RtuSession(boolean resyncOnConnect, int function, int start, int count) {
        decoder = new W610FrameDecoder(resyncOnConnect, function, start, count);
    }

    @Override
    public synchronized byte[] begin(int slave, String requestId, long now, long timeoutMillis) {
        checkTimeout(now);
        W610FrameDecoder.validateSlave(slave);
        if (pending != null || decoder.hasBufferedData()) {
            throw new IllegalStateException("已有请求或未完成帧，禁止重叠轮询");
        }
        if (requestId == null || requestId.isBlank() || timeoutMillis <= 0) {
            throw new IllegalArgumentException("请求编号和超时必须有效");
        }
        deadline = Math.addExact(now, timeoutMillis);
        pending = requestId;
        pendingSlave = slave;
        return decoder.buildReadRequest(slave);
    }

    @Override
    public synchronized List<ProtocolReading> accept(byte[] chunk, long now) {
        checkTimeout(now);
        List<ProtocolReading> readings = new ArrayList<>(1);
        try {
            for (var frame : decoder.accept(chunk)) {
                // RTU 没有请求编号。只归属当前轮询的站号，迟到和重复应答不允许发布。
                if (pending != null && frame.getSlave() == pendingSlave) {
                    readings.add(new ProtocolReading(pending, frame));
                    pending = null;
                }
            }
        } catch (IllegalArgumentException failure) {
            close();
            throw failure;
        }
        return List.copyOf(readings);
    }

    @Override
    public synchronized void checkTimeout(long now) {
        if (closed) {
            throw new IllegalStateException("会话已失效，必须重新连接");
        }
        if (pending != null && now >= deadline) {
            close();
            throw new IllegalStateException("读请求超时，必须重新连接");
        }
    }

    @Override
    public synchronized boolean hasPending() {
        return pending != null;
    }

    @Override
    public synchronized boolean hasBufferedData() {
        return decoder.hasBufferedData();
    }

    @Override
    public synchronized void close() {
        closed = true;
        pending = null;
        decoder.clear();
    }

    @Override
    public synchronized long crcErrors() {
        return decoder.crcErrors();
    }

    @Override
    public synchronized boolean canRetryPartialRead(byte[] originalRequest) {
        // 重新构造授权的读取请求逐字节比较，约束站号、寄存器窗口、功能码及 CRC。
        return !closed && pending != null && decoder.hasPartialRead(pendingSlave)
                && Arrays.equals(originalRequest, decoder.buildReadRequest(pendingSlave));
    }
}
