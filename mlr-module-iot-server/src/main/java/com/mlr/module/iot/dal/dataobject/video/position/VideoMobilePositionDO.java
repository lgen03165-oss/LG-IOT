package com.mlr.module.iot.dal.dataobject.video.position;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.mlr.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 视频设备移动位置轨迹；由订阅通知或主动查询写入。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_mobile_position", autoResultMap = true)
@KeySequence("iot_video_mobile_position_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoMobilePositionDO extends TenantBaseDO {

    /** 位置记录主键。 */
    @TableId
    private Long id;
    /** 来源视频设备主键。 */
    private Long deviceId;
    /** 来源视频通道主键，设备级位置为空。 */
    private Long channelId;
    /** 上报报文中的设备编码。 */
    private String sourceDeviceCode;
    /** 上报报文中的通道编码。 */
    private String sourceChannelCode;
    /** 设备上报的定位时间。 */
    private LocalDateTime reportTime;
    /** 经度，度。 */
    private BigDecimal longitude;
    /** 纬度，度。 */
    private BigDecimal latitude;
    /** 海拔高度，米。 */
    private BigDecimal altitude;
    /** 速度，公里每小时。 */
    private BigDecimal speed;
    /** 方向角，度，正北为 0 顺时针增加。 */
    private BigDecimal direction;
    /** 坐标系，如 WGS84 或 GCJ02。 */
    private String geoCoordSys;
    /** 数据来源 NOTIFY 订阅通知、QUERY 主动查询。 */
    private String source;
}
