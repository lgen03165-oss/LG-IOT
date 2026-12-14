package com.mlr.module.iot.controller.admin.video.platform.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.*;

import lombok.Data;
import lombok.ToString;

/** 上级平台保存请求；运行态字段不可写，密码留空表示保留原值。 */
@Data
public class VideoPlatformSaveReqVO {

    @Schema(description = "上级平台主键")
    private Long id;

    @Schema(description = "上级平台名称")
    @NotBlank
    @Size(max = 255)
    private String name;

    @Schema(description = "上级平台20位国标编码")
    @NotBlank
    @Pattern(regexp = "[0-9]{20}")
    private String serverGbId;

    @Schema(description = "上级平台国标域，留空取编码前10位")
    @Size(max = 10)
    private String serverGbDomain;

    @Schema(description = "上级平台信令地址")
    @NotBlank
    @Size(max = 255)
    private String serverHost;

    @Schema(description = "上级平台信令端口")
    @NotNull
    @Min(1)
    @Max(65535)
    private Integer serverPort;

    @Schema(description = "本平台在该上级中的20位国标编码")
    @NotBlank
    @Pattern(regexp = "[0-9]{20}")
    private String localGbId;

    @Schema(description = "注册用户名，留空使用本平台国标编码")
    @Size(max = 64)
    private String username;

    @Schema(description = "注册密码，留空保留原值")
    @Size(max = 200)
    @ToString.Exclude
    private String password;

    @Schema(description = "信令传输方式UDP或TCP")
    @NotBlank
    @Pattern(regexp = "UDP|TCP")
    private String transport = "UDP";

    @Schema(description = "与上级交互的XML字符集")
    @NotBlank
    @Size(max = 32)
    private String characterSet = "GB2312";

    @Schema(description = "注册有效期，秒")
    @NotNull
    @Min(60)
    @Max(86400)
    private Integer expires = 3600;

    @Schema(description = "保活周期，秒")
    @NotNull
    @Min(5)
    @Max(3600)
    private Integer keepaliveInterval = 60;

    @Schema(description = "允许连续保活失败次数")
    @NotNull
    @Min(1)
    @Max(10)
    private Integer keepaliveTimeoutCount = 3;

    @Schema(description = "目录应答每包条数")
    @NotNull
    @Min(1)
    @Max(100)
    private Integer catalogGroupSize = 1;

    @Schema(description = "是否允许上级下发云台与设备控制")
    @NotNull
    private Boolean ptzEnabled = true;

    @Schema(description = "推流是否启用RTCP保活")
    @NotNull
    private Boolean rtcpEnabled = false;

    @Schema(description = "目录变化是否主动推送")
    @NotNull
    private Boolean autoPushCatalog = true;

    @Schema(description = "指定发送媒体流的媒体节点")
    private Long mediaServerId;

    @Schema(description = "向上级发送媒体流时公布的本端地址")
    @Size(max = 255)
    private String sendStreamHost;

    @Schema(description = "本平台对外声明的行政区划编码")
    @Size(max = 32)
    private String civilCode;

    @Schema(description = "本平台对外声明的厂商")
    @Size(max = 255)
    private String manufacturer;

    @Schema(description = "本平台对外声明的型号")
    @Size(max = 255)
    private String model;

    @Schema(description = "本平台对外声明的安装地址")
    @Size(max = 512)
    private String address;

    @Schema(description = "注册方式")
    @NotNull
    @Min(1)
    @Max(3)
    private Integer registerWay = 1;

    @Schema(description = "保密属性")
    @NotNull
    @Min(0)
    @Max(1)
    private Integer secrecy = 0;

    @Schema(description = "是否启用级联")
    @NotNull
    private Boolean enabled = false;
}
