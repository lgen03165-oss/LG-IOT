package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

import java.util.List;

/** 发布后供协议网关原子应用的完整接入配置。 */
@Data
public class IotAccessRuntimeConfigDTO {
    /** 接入网关编号。 */
    private Long gatewayId;

    /** 目标发布版本编号。 */
    private Long releaseId;

    /** 已收到应用或停止确认的最近版本，首次接管旧入口前为空。 */
    private Long lastAppliedReleaseId;

    /** 目标部署节点标识。 */
    private String nodeCode;

    /** 网关名称。 */
    private String name;

    /** 发布快照是否启用该网关。 */
    private Boolean enabled;

    /** 网络传输类型。 */
    private String transport;

    /** 网关容器内的监听地址。 */
    private String host;

    /** 网关容器内的监听端口。 */
    private Integer port;

    /** 协议驱动标识。 */
    private String driverKey;

    /** 协议包版本。 */
    private String version;

    /** 通过部署目录提供的 JAR 文件名。 */
    private String artifactKey;

    /** 协议制品 SHA-256。 */
    private String sha256;

    /** 单次读请求超时毫秒数。 */
    private Long requestTimeoutMillis;

    /** 是否允许在新连接上查找首个有效帧边界。 */
    private Boolean resyncOnConnect;

    /** 是否允许同站半帧只读补读一次，历史配置缺省关闭。 */
    private Boolean partialReadRetry;

    /** 发布快照中允许的设备绑定。 */
    private List<IotAccessBindingDTO> bindings;

    /** 节点冷启动时可恢复的最近一次已确认快照。 */
    private IotAccessRuntimeConfigDTO fallback;
}
