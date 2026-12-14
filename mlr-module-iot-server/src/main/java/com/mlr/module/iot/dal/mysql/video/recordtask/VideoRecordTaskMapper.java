package com.mlr.module.iot.dal.mysql.video.recordtask;

import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskDO;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.*;
import java.util.List;

/** 录像任务台账；网络副作用必须在认领短事务提交后执行。 */
@Mapper
public interface VideoRecordTaskMapper extends BaseMapperX<VideoRecordTaskDO> {
    @Select("SELECT * FROM iot_video_record_task WHERE tenant_id=#{tenantId} AND requester_user_id=#{userId} AND request_id=#{requestId} AND deleted=0")
    VideoRecordTaskDO selectByRequest(@Param("tenantId") Long tenantId, @Param("userId") Long userId, @Param("requestId") String requestId);

    @Select("SELECT * FROM iot_video_record_task WHERE tenant_id=#{tenantId} AND requester_user_id=#{userId} AND id=#{id} AND deleted=0 FOR UPDATE")
    VideoRecordTaskDO selectOwnedForUpdate(@Param("tenantId") Long tenantId, @Param("userId") Long userId, @Param("id") Long id);

    @Select("SELECT * FROM iot_video_record_task WHERE tenant_id=#{tenantId} AND operation_id=#{operationId} AND deleted=0")
    VideoRecordTaskDO selectByOperation(@Param("tenantId") Long tenantId, @Param("operationId") String operationId);

    @Select("SELECT * FROM iot_video_record_task WHERE tenant_id=#{tenantId} AND id=#{id} AND deleted=0 FOR UPDATE")
    VideoRecordTaskDO selectForUpdate(@Param("tenantId") Long tenantId, @Param("id") Long id);

    /** 仅用于已核验节点的内部回调恢复租户；完整流名全局不复用。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM iot_video_record_task WHERE media_server_id=#{nodeId} AND app=#{app} AND stream=#{stream} AND deleted=0")
    VideoRecordTaskDO selectBySource(@Param("nodeId") Long nodeId, @Param("app") String app, @Param("stream") String stream);

    /**
     * 跨租户有界认领，只改台账，调用方须使用短事务。
     * 提交阶段失联只能进入未知核验；版本仅围栏数据库回写，不能围栏外部系统。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select(value = """
        <script>
        WITH due AS (
            SELECT id FROM iot_video_record_task
            WHERE deleted=0 AND next_attempt_at &lt;= statement_timestamp()
              AND (claim_until IS NULL OR claim_until &lt;= statement_timestamp())
              AND (state NOT IN ('SUCCEEDED','FAILED','CANCELLED','PARTIAL') OR cleanup_required
                OR EXISTS (SELECT 1 FROM iot_video_record_task_file file
                    WHERE file.tenant_id=iot_video_record_task.tenant_id
                      AND file.task_id=iot_video_record_task.id AND file.held=true))
              AND length(trim(#{worker})) BETWEEN 1 AND 128
            ORDER BY next_attempt_at,id
            LIMIT GREATEST(0,LEAST(#{limit},100))
            FOR UPDATE SKIP LOCKED
        )
        UPDATE iot_video_record_task AS task
        SET claim_owner=#{worker},
            claim_version=task.claim_version+1,
            claim_until=statement_timestamp()+make_interval(secs =&gt; GREATEST(1,LEAST(#{claimSeconds},3600))),
            state=CASE WHEN task.state IN ('STARTING','SUBMITTING') THEN 'SUBMISSION_UNKNOWN' ELSE task.state END,
            attempt_count=task.attempt_count+1
        FROM due WHERE task.id=due.id RETURNING task.*
        </script>
        """, affectData = true)
    List<VideoRecordTaskDO> claimDue(@Param("worker") String worker, @Param("limit") int limit, @Param("claimSeconds") int claimSeconds);

    /**
     * 回写必须持有未过期版本，并符合状态迁移；完成须已有可信封口。
     * 终态只能维持原状态执行清理；未知提交只能核验，不允许重新提交。
     */
    @Update("""
        <script>
        UPDATE iot_video_record_task SET state=#{task.state},next_attempt_at=#{task.nextAttemptAt},
          error_code=#{task.errorCode},cleanup_required=#{task.cleanupRequired},
          recording_requested=recording_requested OR #{task.recordingRequested},
          cancel_requested=cancel_requested OR #{task.cancelRequested},
          call_id=COALESCE(call_id,#{task.callId}),assistant_task_id=COALESCE(assistant_task_id,#{task.assistantTaskId}),
          transfer_ended_at=COALESCE(transfer_ended_at,#{task.transferEndedAt}),
          recording_stopped_at=COALESCE(recording_stopped_at,#{task.recordingStoppedAt}),
          manifest_verified_at=COALESCE(manifest_verified_at,#{task.manifestVerifiedAt}),
          finished_at=COALESCE(finished_at,#{task.finishedAt}),
          claim_owner=NULL,claim_until=NULL
        WHERE tenant_id=#{task.tenantId} AND id=#{task.id} AND deleted=0
          AND claim_owner=#{task.claimOwner} AND claim_version=#{task.claimVersion}
          AND claim_until &gt; statement_timestamp()
          AND NOT (cancel_requested AND NOT #{task.cancelRequested})
          AND (call_id IS NULL OR #{task.callId} IS NULL OR call_id=#{task.callId})
          AND (assistant_task_id IS NULL OR #{task.assistantTaskId} IS NULL OR assistant_task_id=#{task.assistantTaskId})
          AND (state=#{task.state}
            OR (state='ACCEPTED' AND #{task.state} IN ('STARTING','SUBMITTING','FAILED','CANCELLED'))
            OR (state='STARTING' AND #{task.state} IN ('RECEIVING','SUBMISSION_UNKNOWN','FAILED','CANCELLED','PARTIAL'))
            OR (state='SUBMITTING' AND #{task.state} IN ('PROCESSING','SUBMISSION_UNKNOWN','FAILED','CANCELLED','PARTIAL'))
            OR (state='RECEIVING' AND #{task.state} IN ('FINALIZING','SUBMISSION_UNKNOWN','FAILED','CANCELLED','PARTIAL'))
            OR (state='PROCESSING' AND #{task.state} IN ('VERIFYING','FAILED','CANCELLED','PARTIAL'))
            OR (state='SUBMISSION_UNKNOWN' AND #{task.state} IN ('PROCESSING','VERIFYING','RECEIVING','FINALIZING','FAILED','CANCELLED','PARTIAL'))
            OR (state IN ('FINALIZING','VERIFYING') AND #{task.state} IN ('SUCCEEDED','FAILED','CANCELLED','PARTIAL')))
          AND (#{task.state} &lt;&gt; 'SUCCEEDED' OR CAST(#{task.manifestVerifiedAt} AS timestamp) IS NOT NULL)
        </script>
        """)
    int updateClaimed(@Param("task") VideoRecordTaskDO task);

    @Update("""
        <script>
        UPDATE iot_video_record_task
        SET claim_until=statement_timestamp()+make_interval(secs =&gt; GREATEST(1,LEAST(#{seconds},3600)))
        WHERE tenant_id=#{tenantId} AND id=#{id} AND deleted=0
          AND claim_owner=#{owner} AND claim_version=#{version} AND claim_until &gt; statement_timestamp()
        </script>
        """)
    int renewClaim(@Param("tenantId") Long tenantId, @Param("id") Long id,
                   @Param("owner") String owner, @Param("version") Long version, @Param("seconds") int seconds);
}
