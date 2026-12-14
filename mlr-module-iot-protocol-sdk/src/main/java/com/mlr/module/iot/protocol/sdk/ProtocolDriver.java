package com.mlr.module.iot.protocol.sdk;

/** 接入协议插件入口。驱动只处理字节和会话状态，监听、调度与发布由网关管理。 */
public interface ProtocolDriver {

    /** 返回发布快照登记的驱动唯一编码。 */
    String getDriverKey();

    /** 返回发布快照登记的 Maven 制品版本。 */
    String getVersion();

    /** 返回写入原始报文元数据的解析器版本。 */
    String getParserVersion();

    /** 创建新连接专用的会话。同一驱动可在多个连接上同时创建会话。 */
    default ProtocolSession openSession(int slave, boolean resyncOnConnect) {
        throw new UnsupportedOperationException("该驱动未实现轮询");
    }

    /** 声明主动上报模式，旧驱动默认只读轮询。 */
    default boolean isPush() {
        return false;
    }

    /** 主动上报连接只接收字节，不发起轮询，每个会话绑定唯一设备。 */
    default ProtocolSession openPushSession() {
        throw new UnsupportedOperationException("该驱动未实现主动上报");
    }

    /** 可用于产品点位映射的寄存器数量，纯属性驱动默认不开放寄存器映射。 */
    default int registerCount() {
        return 0;
    }

    /** 由驱动定义协议异常的事件标识。 */
    default String exceptionEvent() {
        return "protocolException";
    }

    /** 离线解析完整样例，返回原始十六进制和按接收顺序解析的协议帧。 */
    ProtocolDecodeResult decode(byte[] payload);

    /** 可选的连续寄存器读取能力。实现须返回独立配置的驱动，不能修改共享实例。 */
    default ProtocolDriver withReadWindow(int function, int start, int count) {
        throw new IllegalArgumentException("所选协议不支持配置只读寄存器范围");
    }

    /** 记录采集来源使用的实际读取首地址。 */
    default int registerStart() {
        return 0;
    }
}
