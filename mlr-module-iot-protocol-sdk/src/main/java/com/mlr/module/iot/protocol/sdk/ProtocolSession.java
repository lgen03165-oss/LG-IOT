package com.mlr.module.iot.protocol.sdk;

import java.util.List;

/** 单个已确认设备连接的协议状态。所有时间参数使用同一来源的单调毫秒值。 */
public interface ProtocolSession extends AutoCloseable {

    /** 开始一笔只读轮询，返回由网关发送的字节。请求未结束时禁止开始下一笔。 */
    default byte[] begin(int slave, String requestId, long now, long timeoutMillis) {
        throw new UnsupportedOperationException("主动上报会话不能发起轮询");
    }

    /** 接收任意分段的报文并关联在途请求。返回值只包含可确认归属的应答。 */
    List<ProtocolReading> accept(byte[] chunk, long now);

    /** 核对在途请求的截止时间，超时后关闭该会话并抛出异常。 */
    default void checkTimeout(long now) {
        // 主动上报无在途请求，残帧超时由监听统一控制。
    }

    /** 返回是否还有尚未完成的轮询。 */
    default boolean hasPending() {
        return false;
    }

    /** 累计校验失败次数，包括可恢复的首帧同步错误。 */
    default long crcErrors() {
        return 0;
    }

    /** 返回是否存在未接收完整的帧。 */
    boolean hasBufferedData();

    /** 清理连接状态，禁止继续接收或发起请求。 */
    @Override
    void close();

    /**
     * 仅在确认收到当前只读请求的半帧时，允许宿主在原截止时间内重发原字节一次。
     * 不改变在途请求或解码缓存。旧驱动、主动上报和未实现此能力的协议默认禁止补读。
     */
    default boolean canRetryPartialRead(byte[] originalRequest) {
        return false;
    }
}
