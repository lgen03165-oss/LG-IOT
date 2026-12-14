package com.mlr.module.iot.dal.dataobject.video.platform;

import com.mlr.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.*;

import lombok.Data;
import lombok.EqualsAndHashCode;

/** 共享给上级平台的通道；可按平台单独覆盖对外编码与名称。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_platform_channel", autoResultMap = true)
@KeySequence("iot_video_platform_channel_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoPlatformChannelDO extends TenantBaseDO {

    /** 共享通道关系主键。 */
    @TableId
    private Long id;
    /** 上级平台主键。 */
    private Long platformId;
    /** 视频通道主键。 */
    private Long channelId;
    /** 该上级平台内使用的通道编码覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String customGbId;
    /** 该上级平台内使用的通道名称覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String customName;
    /** 该上级平台内使用的行政区划覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String customCivilCode;
    /** 该上级平台内使用的父节点编码覆盖值。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String customParentId;
}
