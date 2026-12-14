package com.mlr.module.iot.controller.admin.video.channel.vo;

import java.util.List;

import lombok.*;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.framework.common.util.object.BeanUtils;

/** 视频通道响应，密钥不回显。 */
@Data
public class VideoChannelRespVO {
    /** 当前对象已配置的监管类型，未启用时返回空数组。 */
    private List<String> noticeTypes = List.of();
    @Schema(description = "视频通道数据库主键")
    private Long id;
    @Schema(description = "通道所属的 System 部门编号，未分配时为空")
    private Long deptId;
    @Schema(description = "所属视频父设备数据库主键")
    private Long deviceId;
    @Schema(description = "设备目录原始通道国标号，对应原wvp_device_channel.device_id")
    private String sourceChannelId;
    @Schema(description = "统一对外通道国标号，原gb_device_id为空时取原始通道号")
    private String gbChannelId;
    @Schema(description = "对外覆盖名称")
    private String gbName;
    @Schema(description = "对外覆盖厂家")
    private String gbManufacturer;
    @Schema(description = "对外覆盖型号")
    private String gbModel;
    @Schema(description = "对外覆盖归属单位")
    private String gbOwner;
    @Schema(description = "对外覆盖行政区划")
    private String gbCivilCode;
    @Schema(description = "对外覆盖警区")
    private String gbBlock;
    @Schema(description = "对外覆盖安装地址")
    private String gbAddress;
    @Schema(description = "对外覆盖父节点")
    private String gbParentId;
    @Schema(description = "对外覆盖业务分组")
    private String gbBusinessGroupId;
    @Schema(description = "对外覆盖摄像机类型")
    private Integer gbPtzType;
    @Schema(description = "对外覆盖经度")
    private BigDecimal gbLongitude;
    @Schema(description = "对外覆盖纬度")
    private BigDecimal gbLatitude;
    @Schema(description = "对外覆盖注册方式")
    private Integer gbRegisterWay;
    @Schema(description = "对外覆盖保密属性")
    private Integer gbSecrecy;

    @Schema(description = "通道显示名称")
    private String name;
    @Schema(description = "通道厂商")
    private String manufacturer;
    @Schema(description = "通道型号")
    private String model;
    @Schema(description = "归属单位")
    private String owner;
    @Schema(description = "行政区划编码")
    private String civilCode;
    @Schema(description = "安装位置描述")
    private String address;
    @Schema(description = "目录上报父通道编码，不是数据库主键")
    private String parentChannelCode;
    @Schema(description = "目录上报的子通道数量")
    private Integer subCount;
    @Schema(description = "目录上报的父节点标记")
    private Boolean parental;
    @Schema(description = "目录项类型")
    private String channelType;
    @Schema(description = "是否包含音频")
    private Boolean hasAudio;
    @Schema(description = "是否为国标音频输出口，不支持视频预览")
    private boolean audioOutput;
    @Schema(description = "配置的厂商 SDP 码流属性，空值使用设备默认")
    private String streamIdentification;
    @Schema(description = "国标云台类型，0未知")
    private Integer ptzType;
    @Schema(description = "经度，度")
    private BigDecimal longitude;
    @Schema(description = "纬度，度")
    private BigDecimal latitude;
    @Schema(description = "经纬度坐标系")
    private String geoCoordSys;
    @Schema(description = "同租户GROUP组织主键")
    private Long groupId;
    @Schema(description = "同租户REGION组织主键")
    private Long regionId;
    @Schema(description = "同租户录像计划主键")
    private Long recordPlanId;
    @Schema(description = "是否支持语音广播")
    private Boolean enableBroadcast;
    @Schema(description = "运行态通道在线状态，只读")
    private Boolean online;
    @Schema(description = "APP对讲已接通且具有已核验的真实音频资源")
    private Boolean appTalkSupported = false;
    @Schema(description = "APP有界云台控制已接通；目录云台类型不构成停止能力核验")
    private Boolean appPtzSupported = false;
    @Schema(description = "运行态最后目录同步时间，只读")
    private LocalDateTime lastCatalogTime;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
    /** 将持久化对象转换为不含密钥的接口对象。 */
    @Schema(description = "运行态是否正在播，只读")
    private Boolean streaming;
    @Schema(description = "通道封面访问地址，只读")
    private String snapshotUrl;
    @Schema(description = "通道封面截取时间，只读")
    private java.time.LocalDateTime snapshotTime;

    public static VideoChannelRespVO from(VideoChannelDO value) {
        VideoChannelRespVO result = BeanUtils.toBean(value, VideoChannelRespVO.class);
        result.setAudioOutput(value.isAudioOutput());
        return result;
    }
}
