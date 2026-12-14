package com.mlr.module.iot.protocol.sdk;

/** 已与网关轮询编号关联的协议应答。 */
public final class ProtocolReading {

    private final String requestId;
    private final ProtocolFrame frame;

    /** 保留原请求编号及驱动解析得到的完整帧。 */
    public ProtocolReading(String requestId, ProtocolFrame frame) {
        this.requestId = requestId;
        this.frame = frame;
    }

    public String getRequestId() {
        return requestId;
    }

    public ProtocolFrame getFrame() {
        return frame;
    }
}
