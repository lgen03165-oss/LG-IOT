package com.mlr.module.iot.controller.admin.video.channel.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 统一通道对外覆盖值。
 *
 * <p>只改平台对外公布的那一份，设备上报的原始值保持不动；留空表示该项不覆盖，回退到设备上报值。
 */
@Data
public class VideoChannelOverrideReqVO {

    @Schema(description = "视频通道数据库主键")
    @NotNull
    private Long id;

    @Schema(description = "对外通道国标编号，20位数字")
    @Pattern(regexp = "[0-9]{20}")
    private String gbChannelId;

    @Schema(description = "对外名称")
    @Size(max = 255)
    private String gbName;

    @Schema(description = "对外厂商")
    @Size(max = 255)
    private String gbManufacturer;

    @Schema(description = "对外型号")
    @Size(max = 255)
    private String gbModel;

    @Schema(description = "对外归属单位")
    @Size(max = 255)
    private String gbOwner;

    @Schema(description = "对外行政区划编码")
    @Size(max = 32)
    private String gbCivilCode;

    @Schema(description = "对外警区")
    @Size(max = 64)
    private String gbBlock;

    @Schema(description = "对外安装位置")
    @Size(max = 512)
    private String gbAddress;

    @Schema(description = "对外上级目录编码")
    @Size(max = 20)
    private String gbParentId;

    @Schema(description = "对外业务分组编码")
    @Size(max = 20)
    private String gbBusinessGroupId;

    @Schema(description = "对外云台类型编码")
    private Integer gbPtzType;

    @Schema(description = "对外经度")
    private BigDecimal gbLongitude;

    @Schema(description = "对外纬度")
    private BigDecimal gbLatitude;

    @Schema(description = "对外注册方式")
    private Integer gbRegisterWay;

    @Schema(description = "对外保密属性")
    private Integer gbSecrecy;
}
