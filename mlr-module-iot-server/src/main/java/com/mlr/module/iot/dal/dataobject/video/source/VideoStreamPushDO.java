package com.mlr.module.iot.dal.dataobject.video.source;

import com.mlr.framework.mybatis.core.type.EncryptTypeHandler;
import com.mlr.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;

import lombok.*;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 外部推流来源。
 *
 * <p>流由外部推流端主动推上来，平台只负责鉴权、登记和状态跟踪，不代替推流端建立流。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "iot_video_stream_push", autoResultMap = true)
@KeySequence("iot_video_stream_push_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
public class VideoStreamPushDO extends TenantBaseDO {
    /** 推流来源主键。 */
    @TableId
    private Long id;
    /** 推流来源名称。 */
    private String name;
    /** 媒体应用名，与流标识一起构成媒体节点上的流地址。 */
    private String app;
    /** 媒体流标识。 */
    private String stream;
    /** 推流所在平台共享媒体节点；未推流时为空。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long mediaServerId;
    /** 推流鉴权密钥密文；只在校验推流请求时解密比对，不回传页面。 */
    @ToString.Exclude
    @TableField(typeHandler = EncryptTypeHandler.class, updateStrategy = FieldStrategy.NOT_EMPTY)
    private String pushKey;
    /** 是否保留音频。 */
    private Boolean enableAudio;
    /** 推流时是否自动录制 MP4。 */
    private Boolean enableMp4;
    /** 运行态是否正在推流，只读。 */
    private Boolean pushing;
    /** 运行态本次推流开始时间，只读。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime pushStartTime;
    /** 逐字段保留的来源元数据。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    @ToString.Exclude
    private Map<String, Object> extra;
}
