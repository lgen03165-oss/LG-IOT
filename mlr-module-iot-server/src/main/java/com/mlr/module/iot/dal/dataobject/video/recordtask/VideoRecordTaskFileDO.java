package com.mlr.module.iot.dal.dataobject.video.recordtask;

import com.mlr.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.time.LocalDateTime;

/** 录像持久文件关联与保护台账。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("iot_video_record_task_file")
@KeySequence("iot_video_record_task_file_seq")
public class VideoRecordTaskFileDO extends TenantBaseDO {
    /** 关联编号。 */
    @TableId
    private Long id;
    /** 同租户任务编号。 */
    private Long taskId;
    /** 固定媒体节点编号。 */
    private Long mediaServerId;
    /** 实际媒体录像索引编号，助手结果不得伪装索引。 */
    private Long recordId;
    /** 文件字节数。 */
    private Long fileSize;
    /** 媒体时长，毫秒。 */
    private Long durationMs;
    /** 文件角色。 */
    private String role;
    /** 受控目录种类。 */
    private String directoryKind;
    /** 真实规范化节点路径。 */
    private String filePath;
    /** 规范化路径摘要，命中后仍须比较完整路径。 */
    private String pathHash;
    /** 元数据观察版本，不能作为可信内容证明。 */
    private String metadataVersion;
    /** 可信内容摘要或不可变版本，缺少可信能力时为空。 */
    private String contentDigest;
    /** 冻结输入顺序。 */
    private Integer ordinal;
    /** 是否仍持有文件保护权。 */
    private Boolean held;
    /** 完成回调时间。 */
    private LocalDateTime completedAt;
    /** 可信内容与真实非空文件核验时间。 */
    private LocalDateTime verifiedAt;
}
