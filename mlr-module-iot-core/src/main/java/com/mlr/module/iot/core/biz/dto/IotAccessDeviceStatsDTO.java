package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

/** 单台设备在本次监听周期内的采集观测，时间使用 Unix 毫秒，未观测时为空。 */
@Data
public class IotAccessDeviceStatsDTO {
    /** 已验证归属的设备编号。 */
    private Long deviceId;
    /** 所属链路当前是否连接，不代表设备已返回有效报文。 */
    private boolean connected;
    /** 最近建立连接时间。 */
    private Long connectedAt;
    /** 收到可关联设备的报文时间。 */
    private Long receivedAt;
    /** 最近有效属性解码时间。 */
    private Long decodedAt;
    /** 最近向消息总线投递完成时间。 */
    private Long sentAt;
    /** 最近成功解析的帧数。 */
    private long decoded;
    /** 协议校验失败或异常响应次数。 */
    private long errors;
    /** CRC 校验失败次数。 */
    private long crcErrors;
    /** 残帧等待超时次数。 */
    private long partialTimeouts;
    /** 请求等待超时次数。 */
    private long pollTimeouts;
    /** 最近一次可归属的完整应答，长度超限时不保留。 */
    private String rawHex;

    /** 由管理端按授权设备档案补全的名称。 */
    private String deviceName;
    /** 当前运行快照中确定的驱动标识。 */
    private String driverKey;
    /** 链路标识。 */
    private String connectionKey;
    /** 轮询设备的从站地址，主动上报时为空。 */
    private Integer slave;
    /** 后台查询到的最近上行属性消息存储时间，未查询到时为空。 */
    private Long storedAt;

    /** 逻辑轮询数，补读不重复计入。 */
    private long polls;
    /** 通过协议检查的完整应答数，包含设备异常应答。 */
    private long completeFrames;
    /** 同站只读补读次数。 */
    private long readRetries;
    /** 补读后收到有效属性的逻辑轮询数。 */
    private long recoveredReads;
    /** 仅内部回执使用的最近已结束轮询编号，管理端响应前移除。 */
    private java.util.List<String> recentPollIds;
    /** 本次核对的已完成轮询数，未配置时序查询或无权限时不返回。 */
    private Integer sampledPolls;
    /** 已确认写入属性上报消息的轮询数，不以消息投递成功代替入库。 */
    private Integer storedPolls;
}
