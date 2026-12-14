package com.mlr.module.iot.controller.admin.access.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 查询网络组件。 */
@Data
@Schema(description = "网络组件响应")
public class IotAccessNetworkRespVO {

    @Schema(description = "档案自增编号")
    private Long id;

    @Schema(description = "网络组件名称")
    private String name;

    @Schema(description = "是否启用")
    private Boolean enabled;

    @Schema(description = "所属部署节点标识")
    private String nodeCode;

    @Schema(description = "传输方式，一期运行端支持 TCP")
    private String transport;

    @Schema(description = "网关监听地址")
    private String host;

    @Schema(description = "网关监听端口")
    private Integer port;
}
