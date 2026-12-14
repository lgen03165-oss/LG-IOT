package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

import java.util.List;

/** 协议节点申请或续约本次运行资格，节点编码只能由一个有效实例持有。 */
@Data
public class IotAccessRuntimeSyncDTO {

    /** 部署配置中登记的逻辑节点编码。 */
    private String nodeCode;

    /** 本次持有周期由网关生成的随机实例标识，重获资格时必须换新。 */
    private String instanceId;

    /** 节点 YAML 中启用的旧 W610 设备编号与监听端口，空集合表示已移除旧入口。 */
    private List<IotAccessLegacyDeviceDTO> legacyDevices;
}
