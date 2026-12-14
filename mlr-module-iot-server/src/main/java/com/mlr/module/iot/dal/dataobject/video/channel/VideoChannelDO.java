package com.mlr.module.iot.dal.dataobject.video.channel;

import com.mlr.framework.tenant.core.db.TenantBaseDO;
import com.mlr.framework.mybatis.core.type.EncryptTypeHandler;
import com.baomidou.mybatisplus.annotation.*;
import lombok.*;
import java.util.Map;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import java.time.LocalDateTime;
import java.math.BigDecimal;

/** 视频通道持久化对象；租户与审计字段复用平台底座。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_channel", autoResultMap = true)
@KeySequence("iot_video_channel_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoChannelDO extends TenantBaseDO {
    /** 视频通道数据库主键。 */
    @TableId
    private Long id;
    /** 通道所属的 System 部门，未分配时不进入仓储目录。 */
    // 通用档案更新及目录刷新不能覆盖经独立授权保存的部门。
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Long deptId;
    /** 所属视频父设备数据库主键；非国标来源为空。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long deviceId;
    /** 通道来源 GB28181 国标设备、PUSH 外部推流、PROXY 拉流代理。 */
    private String sourceType;
    /** 非国标来源的来源记录主键，按 sourceType 解释。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long sourceId;
    /** 设备目录上报的原始通道编码，可能是通道号、业务分组或行政区划编码。 */
    private String sourceChannelId;
    /** 对外统一国标编码覆盖值；为空时对外使用原始通道编码。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gbChannelId;
    /** 目录节点类型 CHANNEL、BUSINESS_GROUP、VIRTUAL_GROUP、CIVIL_CODE。 */
    private String channelType;
    /** 是否目录子节点容器，1 表示其下还有通道。 */
    private Boolean parental;
    /** 通道显示名称。 */
    private String name;
    /** 管理员自定义名称，非空时页面优先展示，目录同步不覆盖。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String customName;
    /** 通道厂商。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String manufacturer;
    /** 通道型号。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String model;
    /** 归属单位。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String owner;
    /** 行政区划编码。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String civilCode;
    /** 警区。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String block;
    /** 安装位置描述。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String address;
    /** 目录上报父通道编码，不是数据库主键。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String parentChannelCode;
    /** 目录上报业务分组编码。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String businessGroupId;
    /** 是否包含音频。 */
    private Boolean hasAudio;
    /** 国标云台类型，0未知1球机2半球3固定枪机4遥控枪机。 */
    private Integer ptzType;
    /** 码流标识，如 main 主码流、sub 子码流。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String streamIdentification;
    /** 目录上报的子节点数量。 */
    private Integer subCount;
    /** 地图显示层级，0 表示未设置。 */
    private Integer mapLevel;
    /** 经度，度。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal longitude;
    /** 纬度，度。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal latitude;
    /** 经纬度坐标系。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String geoCoordSys;
    /** 同租户GROUP组织主键。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long groupId;
    /** 同租户REGION组织主键。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long regionId;
    /** 同租户录像计划主键。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long recordPlanId;
    /** 对外共享名称覆盖值，为空取 name。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gbName;
    /** 对外共享厂商覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gbManufacturer;
    /** 对外共享型号覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gbModel;
    /** 对外共享归属单位覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gbOwner;
    /** 对外共享行政区划覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gbCivilCode;
    /** 对外共享警区覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gbBlock;
    /** 对外共享安装位置覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gbAddress;
    /** 对外共享父节点编码覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gbParentId;
    /** 对外共享业务分组覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gbBusinessGroupId;
    /** 对外共享云台类型覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer gbPtzType;
    /** 对外共享经度覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal gbLongitude;
    /** 对外共享纬度覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal gbLatitude;
    /** 对外共享注册方式覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer gbRegisterWay;
    /** 对外共享保密属性覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer gbSecrecy;
    /** 是否支持语音广播。 */
    private Boolean enableBroadcast;
    /** 运行态通道在线状态，只读。 */
    private Boolean online;
    /** 运行态最后目录同步时间，只读。 */
    private LocalDateTime lastCatalogTime;
    /** 通道封面访问地址，只读，由截图动作写入。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String snapshotUrl;
    /** 通道封面截取时间，只读。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime snapshotTime;
    /** 按原字段名保留目录与国标覆盖元数据，不放明文凭据。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    @ToString.Exclude
    private Map<String, Object> sourceMetadata;

    /** 国标原始编码第 11 至 13 位为 137 时，目录项是语音输出设备。 */
    public boolean isAudioOutput() {
        return "GB28181".equals(sourceType) && sourceChannelId != null
                && sourceChannelId.matches("[0-9]{10}137[0-9]{7}");
    }
}
