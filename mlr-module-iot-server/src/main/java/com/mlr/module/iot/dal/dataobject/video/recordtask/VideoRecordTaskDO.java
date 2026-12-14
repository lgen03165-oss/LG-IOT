package com.mlr.module.iot.dal.dataobject.video.recordtask;

import com.mlr.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.time.LocalDateTime;

/** 录像持久任务台账。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("iot_video_record_task")
@KeySequence("iot_video_record_task_seq")
public class VideoRecordTaskDO extends TenantBaseDO {
    /** 任务编号。 */
    @TableId
    private Long id;
    /** 申请人编号。 */
    private Long requesterUserId;
    /** 通道编号。 */
    private Long channelId;
    /** 固定媒体节点编号。 */
    private Long mediaServerId;
    /** 认领版本。 */
    private Long claimVersion;
    /** 幂等请求号。 */
    private String requestId;
    /** 请求内容摘要。 */
    private String requestHash;
    /** 任务种类。 */
    private String kind;
    /** 任务状态。 */
    private String state;
    /** 固定应用。 */
    private String app;
    /** 固定完整流名。 */
    private String stream;
    /** 固定代次。 */
    private String generation;
    /** 实际媒体会话编号。 */
    private String operationId;
    /** SIP 会话编号。 */
    private String callId;
    /** 助手任务编号。 */
    private String assistantTaskId;
    /** 认领工作者。 */
    private String claimOwner;
    /** 错误码。 */
    private String errorCode;
    /** 请求开始时间。 */
    private LocalDateTime requestStartTime;
    /** 请求结束时间。 */
    private LocalDateTime requestEndTime;
    /** 下次处理时间。 */
    private LocalDateTime nextAttemptAt;
    /** 数据库时钟认领到期时间。 */
    private LocalDateTime claimUntil;
    /** 传输结束时间。 */
    private LocalDateTime transferEndedAt;
    /** 录制停止时间。 */
    private LocalDateTime recordingStoppedAt;
    /** 可信封口或结果清单核验时间。 */
    private LocalDateTime manifestVerifiedAt;
    /** 明确终结时间。 */
    private LocalDateTime finishedAt;
    /** 下载倍速。 */
    private Integer downloadSpeed;
    /** 处理尝试次数。 */
    private Integer attemptCount;
    /** 是否已保存录制意图。 */
    private Boolean recordingRequested;
    /** 是否仍需清理副作用。 */
    private Boolean cleanupRequired;
    /** 是否保存明确取消意图。 */
    private Boolean cancelRequested;
}
