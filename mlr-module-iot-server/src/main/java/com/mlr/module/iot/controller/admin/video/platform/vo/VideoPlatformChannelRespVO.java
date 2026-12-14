package com.mlr.module.iot.controller.admin.video.platform.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 上级平台配置的共享通道与对外字段。 */
@Schema(description = "管理后台 - 上级平台共享通道")
@Data
@EqualsAndHashCode(callSuper = true)
public class VideoPlatformChannelRespVO extends VideoPlatformShareRespVO {

    @Schema(description = "通道编号")
    private Long channelId;

    @Schema(description = "对外覆盖的行政区划")
    private String customCivilCode;

    @Schema(description = "对外覆盖的上级编码")
    private String customParentId;

}
