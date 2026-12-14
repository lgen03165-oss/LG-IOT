package com.mlr.module.iot.controller.admin.access.vo;

import lombok.Data;

import java.util.List;

/** 发布确认单。设备标识仅包含当前用户有权查询的档案。 */
@Data
public class IotAccessImpactRespVO {
    /** 由服务端生成的草稿和发布基线摘要，仅用于核对本次确认的内容。 */
    private String fingerprint;
    /** 发布后期望的启用状态。 */
    private Boolean enabled;
    /** 目标监听端口。 */
    private Integer port;
    /** 目标节点已取得有效租约。 */
    private Boolean nodeOnline;
    /** 即将应用的设备。 */
    private List<String> included;
    /** 目标中移除的设备，包含运行中的旧版本及尚未确认的发布。 */
    private List<String> removed;
}
