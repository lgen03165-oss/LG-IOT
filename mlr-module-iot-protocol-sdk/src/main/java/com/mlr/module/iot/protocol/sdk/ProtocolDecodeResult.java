package com.mlr.module.iot.protocol.sdk;

import java.util.List;

/** 完整样例的离线解析结果，不包含会话或设备标识。 */
public final class ProtocolDecodeResult {

    private final String hex;
    private final List<ProtocolFrame> frames;

    /** 保留样例和顺序一致的不可变帧列表。 */
    public ProtocolDecodeResult(String hex, List<ProtocolFrame> frames) {
        this.hex = hex;
        this.frames = List.copyOf(frames);
    }

    public String getHex() {
        return hex;
    }

    public List<ProtocolFrame> getFrames() {
        return frames;
    }
}
