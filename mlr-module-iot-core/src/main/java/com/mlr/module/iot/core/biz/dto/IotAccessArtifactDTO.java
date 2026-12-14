package com.mlr.module.iot.core.biz.dto;

import lombok.Data;

/** 固化产品所选协议的制品坐标，历史快照不依赖可编辑的协议档案。 */
@Data
public class IotAccessArtifactDTO {
    /** 协议驱动标识。 */
    private String driverKey;
    /** 驱动版本。 */
    private String version;
    /** 部署目录中的制品文件名。 */
    private String artifactKey;
    /** 完整文件摘要。 */
    private String sha256;
}
