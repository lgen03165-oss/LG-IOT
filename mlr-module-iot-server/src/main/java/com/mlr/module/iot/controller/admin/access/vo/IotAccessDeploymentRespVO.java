package com.mlr.module.iot.controller.admin.access.vo;

import lombok.Data;

/** 来自部署文件的只读设备关联，不对外提供来源 IP、密钥或原始配置。 */
@Data
public class IotAccessDeploymentRespVO {
    /** 配置的监听端口。 */
    private Integer port;
    /** 档案编号。 */
    private Long deviceId;
    /** 设备标识。 */
    private String deviceName;
    /** 设备备注。 */
    private String nickname;
    /** 档案在线状态，和 TCP 会话状态独立。 */
    private Integer state;
    /** 产品编号。 */
    private Long productId;
    /** 所属产品。 */
    private String productName;
    /** 采集站号。 */
    private Integer slave;
    /** 最近一次属性上行入库时间，毫秒。 */
    private Long storedAt;
    /** 存量产品或设备尚需确认企业归属。 */
    private boolean departmentPending;
}
