package com.mlr.module.iot.dal.mysql.video.recordtask;

import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskFileDO;
import org.apache.ibatis.annotations.*;
import java.util.List;

/** 文件关联与临时保护台账，可信内容摘要不得由元数据冒充。 */
@Mapper
public interface VideoRecordTaskFileMapper extends BaseMapperX<VideoRecordTaskFileDO> {
    @Select("SELECT * FROM iot_video_record_task_file WHERE tenant_id=#{tenantId} AND task_id=#{taskId} AND deleted=0 ORDER BY ordinal,id")
    List<VideoRecordTaskFileDO> selectByTask(@Param("tenantId") Long tenantId, @Param("taskId") Long taskId);

    /** 命中摘要后调用方仍须逐字段比较完整路径、版本及固定来源。 */
    @Select("""
        SELECT * FROM iot_video_record_task_file WHERE tenant_id=#{tenantId} AND task_id=#{taskId}
          AND media_server_id=#{nodeId} AND directory_kind=#{directoryKind}
          AND path_hash=#{pathHash} AND metadata_version=#{metadataVersion}
        """)
    VideoRecordTaskFileDO selectByIdentity(@Param("tenantId") Long tenantId, @Param("taskId") Long taskId,
        @Param("nodeId") Long nodeId, @Param("directoryKind") String directoryKind,
        @Param("pathHash") String pathHash, @Param("metadataVersion") String metadataVersion);

    /** 有效持有权不随关联软删除丢失，必须明确释放后才允许清理文件。 */
    @Select("SELECT COUNT(*) FROM iot_video_record_task_file WHERE tenant_id=#{tenantId} AND record_id=#{recordId} AND held=true")
    Long countHeldByRecord(@Param("tenantId") Long tenantId, @Param("recordId") Long recordId);

    /** 仅已明确终结且未知提交对账清理完成的任务可以释放保护。 */
    @Update("""
        UPDATE iot_video_record_task_file AS file SET held=false
        WHERE file.tenant_id=#{tenantId} AND file.task_id=#{taskId} AND file.held=true
          AND EXISTS (SELECT 1 FROM iot_video_record_task AS task
            WHERE task.tenant_id=#{tenantId} AND task.id=#{taskId}
              AND task.state IN ('SUCCEEDED','FAILED','CANCELLED','PARTIAL')
              AND task.cleanup_required=false)
        """)
    int releaseHolds(@Param("tenantId") Long tenantId, @Param("taskId") Long taskId);
}
