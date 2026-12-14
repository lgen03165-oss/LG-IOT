package com.mlr.module.iot.gateway.protocol.w610;

import com.mlr.module.iot.protocol.sdk.ProtocolFrame;
import com.mlr.module.iot.protocol.sdk.ProtocolReading;
import com.mlr.module.iot.protocol.sdk.ProtocolSession;
import com.mlr.protocol.w610.W610Driver;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 旧调用的 W610 会话适配器，实际解析由独立协议工程提供。 */
public final class W610Session {

    public static final String PARSER_VERSION = W610Driver.PARSER_VERSION;

    private final int defaultSlave;
    private final ProtocolSession session;

    /** 创建严格模式会话，使用传入站号作为默认轮询目标。 */
    public W610Session(int slave) {
        this(slave, false);
    }

    /** 创建会话。仅在现场核实存在残帧透传时开启首帧同步。 */
    public W610Session(int slave, boolean resyncOnConnect) {
        defaultSlave = slave;
        session = new W610Driver().openSession(slave, resyncOnConnect);
    }

    /** 向默认从站发起一笔只读轮询。 */
    public byte[] begin(String requestId, long now, long timeoutMillis) {
        return begin(defaultSlave, requestId, now, timeoutMillis);
    }

    /** 向指定从站发起一笔只读轮询。 */
    public byte[] begin(int address, String requestId, long now, long timeoutMillis) {
        return session.begin(address, requestId, now, timeoutMillis);
    }

    /** 接收拆分或拼接的报文并返回当前轮询的完整应答。 */
    public List<Reading> accept(byte[] chunk, long now) {
        return session.accept(chunk, now).stream().map(Reading::new).toList();
    }

    /** 请求超时后关闭会话并要求重新连接。 */
    public void checkTimeout(long now) {
        session.checkTimeout(now);
    }

    public boolean hasBufferedData() {
        return session.hasBufferedData();
    }

    public boolean hasPending() {
        return session.hasPending();
    }

    /** 清理未完成帧与请求。 */
    public void close() {
        session.close();
    }

    /** 保留旧调用使用的记录访问方法，数据由 SDK 应答提供。 */
    public static final class Reading {

        private final String requestId;
        private final Map<String, BigDecimal> properties;
        private final String rawHex;
        private final Integer exceptionCode;

        /** 保留现有读取结果的公开构造方式。 */
        public Reading(String requestId, Map<String, BigDecimal> properties, String rawHex, Integer exceptionCode) {
            this.requestId = requestId;
            this.properties = properties;
            this.rawHex = rawHex;
            this.exceptionCode = exceptionCode;
        }

        private Reading(ProtocolReading reading) {
            this(reading.getRequestId(), reading.getFrame());
        }

        private Reading(String requestId, ProtocolFrame frame) {
            this(requestId, frame.getProperties(), frame.getRawHex(), frame.getExceptionCode());
        }

        public String requestId() {
            return requestId;
        }

        public Map<String, BigDecimal> properties() {
            return properties;
        }

        public String rawHex() {
            return rawHex;
        }

        public Integer exceptionCode() {
            return exceptionCode;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Reading reading
                    && Objects.equals(requestId, reading.requestId)
                    && Objects.equals(properties, reading.properties)
                    && Objects.equals(rawHex, reading.rawHex)
                    && Objects.equals(exceptionCode, reading.exceptionCode);
        }

        @Override
        public int hashCode() {
            int hash = Objects.hashCode(requestId);
            hash = 31 * hash + Objects.hashCode(properties);
            hash = 31 * hash + Objects.hashCode(rawHex);
            return 31 * hash + Objects.hashCode(exceptionCode);
        }

        @Override
        public String toString() {
            return "Reading[requestId=" + requestId + ", properties=" + properties
                    + ", rawHex=" + rawHex + ", exceptionCode=" + exceptionCode + ']';
        }
    }
}
