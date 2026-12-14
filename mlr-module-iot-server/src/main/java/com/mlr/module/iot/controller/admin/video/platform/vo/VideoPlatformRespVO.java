package com.mlr.module.iot.controller.admin.video.platform.vo;

import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformDO;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

import java.time.LocalDateTime;

/** 上级平台响应；不回显注册密码。 */
@Data
public class VideoPlatformRespVO {

    @Schema(description = "上级平台主键")
    private Long id;

    @Schema(description = "上级平台名称")
    private String name;

    @Schema(description = "上级平台国标编码")
    private String serverGbId;

    @Schema(description = "上级平台国标域")
    private String serverGbDomain;

    @Schema(description = "上级平台信令地址")
    private String serverHost;

    @Schema(description = "上级平台信令端口")
    private Integer serverPort;

    @Schema(description = "本平台在该上级中的国标编码")
    private String localGbId;

    @Schema(description = "注册用户名")
    private String username;

    @Schema(description = "信令传输方式")
    private String transport;

    @Schema(description = "XML字符集")
    private String characterSet;

    @Schema(description = "注册有效期，秒")
    private Integer expires;

    @Schema(description = "保活周期，秒")
    private Integer keepaliveInterval;

    @Schema(description = "允许连续保活失败次数")
    private Integer keepaliveTimeoutCount;

    @Schema(description = "目录应答每包条数")
    private Integer catalogGroupSize;

    @Schema(description = "是否允许上级下发控制")
    private Boolean ptzEnabled;

    @Schema(description = "推流是否启用RTCP保活")
    private Boolean rtcpEnabled;

    @Schema(description = "目录变化是否主动推送")
    private Boolean autoPushCatalog;

    @Schema(description = "指定发送媒体流的媒体节点")
    private Long mediaServerId;

    @Schema(description = "向上级发送媒体流时公布的本端地址")
    private String sendStreamHost;

    @Schema(description = "行政区划编码")
    private String civilCode;

    @Schema(description = "厂商")
    private String manufacturer;

    @Schema(description = "型号")
    private String model;

    @Schema(description = "安装地址")
    private String address;

    @Schema(description = "注册方式")
    private Integer registerWay;

    @Schema(description = "保密属性")
    private Integer secrecy;

    @Schema(description = "是否启用级联")
    private Boolean enabled;

    @Schema(description = "运行态注册状态")
    private Boolean online;

    @Schema(description = "最近注册成功时间")
    private LocalDateTime lastRegisterTime;

    @Schema(description = "最近保活时间")
    private LocalDateTime lastKeepaliveTime;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "是否已配置注册密码")
    private Boolean hasPassword;

    /** 由持久化对象生成不含密码的接口对象。 */
    public static VideoPlatformRespVO from(VideoPlatformDO value) {
        VideoPlatformRespVO result = BeanUtils.toBean(value, VideoPlatformRespVO.class);
        result.setHasPassword(value.getPassword() != null && !value.getPassword().isEmpty());
        return result;
    }
}
