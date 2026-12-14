package com.mlr.module.iot.dal.dataobject.video.alarm;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.mlr.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/** 视频告警记录；由设备上报或上级平台转发写入，页面只读与处置。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_alarm", autoResultMap = true)
@KeySequence("iot_video_alarm_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoAlarmDO extends TenantBaseDO {

    /** 告警记录主键。 */
    @TableId
    private Long id;
    /** 告警发生时绑定通道的部门，用于查询和处置的数据范围。 */
    private Long deptId;
    /** 来源视频设备主键，平台级告警为空。 */
    private Long deviceId;
    /** 来源视频通道主键，设备级告警为空。 */
    private Long channelId;
    /** 上报报文中的设备编码，保留原值便于溯源。 */
    private String sourceDeviceCode;
    /** 上报报文中的通道编码，保留原值便于溯源。 */
    private String sourceChannelCode;
    /** 告警级别，1 一级警情至 4 四级，空表示设备未上报。 */
    private Integer alarmPriority;
    /** 告警方式，1 电话 2 设备 3 短信 4 GPS 5 视频 6 设备故障 7 其他。 */
    private Integer alarmMethod;
    /** 告警类型编码，含义随告警方式变化，原样保留。 */
    private String alarmType;
    /** 告警类型扩展参数。 */
    private String alarmTypeParam;
    /** 设备上报的告警发生时间。 */
    private LocalDateTime alarmTime;
    /** 告警描述。 */
    private String alarmDescription;
    /** 告警点经度，度。 */
    private BigDecimal longitude;
    /** 告警点纬度，度。 */
    private BigDecimal latitude;
    /** 告警来源 DEVICE 设备上报、PLATFORM 上级平台、MEDIA 媒体事件。 */
    private String source;
    /** 是否已处置。 */
    private Boolean handled;
    /** 处置时间。 */
    private LocalDateTime handleTime;
    /** 处置人。 */
    private String handler;
    /** 处置说明。 */
    private String handleRemark;
    /** 按原字段名保留的上报报文字段。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    @ToString.Exclude
    private Map<String, Object> extra;
    /** 报警快照访问地址，只读，由截图动作写入。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String snapshotUrl;
}
