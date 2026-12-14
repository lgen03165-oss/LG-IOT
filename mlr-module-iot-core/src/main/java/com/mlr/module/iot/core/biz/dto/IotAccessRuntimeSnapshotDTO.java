package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

import java.util.List;
import java.util.Set;

/** 续约后允许该实例运行的发布快照及仍可独占采集的旧 YAML 端口。 */
@Data
public class IotAccessRuntimeSnapshotDTO {

    /** 节点全部当前发布，包含保留的停用版本。 */
    private List<IotAccessRuntimeConfigDTO> published;

    /** 旧 YAML 绑定完整、没有被平台或其他旧入口占用的端口。 */
    private Set<Integer> allowedLegacyPorts;
}
