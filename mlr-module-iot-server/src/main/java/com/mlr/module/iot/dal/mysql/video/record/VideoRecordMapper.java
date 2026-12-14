package com.mlr.module.iot.dal.mysql.video.record;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import org.apache.ibatis.annotations.Mapper;
import java.util.List;
import com.mlr.module.iot.controller.admin.video.record.vo.VideoRecordPageReqVO;
import com.mlr.framework.common.pojo.PageResult;

/** 视频云录像索引访问；框架自动附加租户与逻辑删除条件。 */
@Mapper
public interface VideoRecordMapper extends BaseMapperX<VideoRecordDO> {
    default VideoRecordDO selectForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<VideoRecordDO>().eq(VideoRecordDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId()).eq(VideoRecordDO::getId, id).last("FOR UPDATE"));
    }
    default PageResult<VideoRecordDO> selectPage(VideoRecordPageReqVO req) {
        return selectPage(req, new LambdaQueryWrapperX<VideoRecordDO>().eq(VideoRecordDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId()).eqIfPresent(VideoRecordDO::getChannelId, req.getChannelId()).eqIfPresent(VideoRecordDO::getMediaServerId, req.getMediaServerId()).betweenIfPresent(VideoRecordDO::getStartTime, req.getStartTime()).orderByDesc(VideoRecordDO::getId));
    }
    default Long countByChannelId(Long id) { return selectCount(new LambdaQueryWrapperX<VideoRecordDO>().eq(VideoRecordDO::getChannelId, id).eq(VideoRecordDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId())); }
    /** 统计引用该媒体节点的活动录像数；节点为平台共享资源，删除前须在忽略租户的上下文中跨租户统计。 */
    default Long countByMediaServerId(Long id) { return selectCount(new LambdaQueryWrapperX<VideoRecordDO>().eq(VideoRecordDO::getMediaServerId, id)); }

    /** 某月里有录像的日期，用于日历打点。 */
    default java.util.List<VideoRecordDO> selectByMonth(Long channelId, java.time.LocalDateTime from,
            java.time.LocalDateTime to) {
        return selectList(new LambdaQueryWrapperX<VideoRecordDO>()
            .eq(VideoRecordDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId())
            .eqIfPresent(VideoRecordDO::getChannelId, channelId)
            .ge(VideoRecordDO::getStartTime, from)
            .lt(VideoRecordDO::getStartTime, to)
            .orderByAsc(VideoRecordDO::getStartTime));
    }

    /** 某通道某时间段内的录像，按时间排序，用于连续回放与打包。 */
    default java.util.List<VideoRecordDO> selectByRange(Long channelId, java.time.LocalDateTime from,
            java.time.LocalDateTime to) {
        return selectList(new LambdaQueryWrapperX<VideoRecordDO>()
            .eq(VideoRecordDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId())
            .eq(VideoRecordDO::getChannelId, channelId)
            .ge(VideoRecordDO::getEndTime, from)
            .le(VideoRecordDO::getStartTime, to)
            .orderByAsc(VideoRecordDO::getStartTime));
    }

    /** 查找与半开时间窗相交的索引，多读一条用于识别不可完整核验的结果。 */
    default List<VideoRecordDO> selectForExactWindow(Long channelId, java.time.LocalDateTime from,
            java.time.LocalDateTime to, int limit) {
        return selectList(new LambdaQueryWrapperX<VideoRecordDO>()
            .eq(VideoRecordDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId())
            .eq(VideoRecordDO::getChannelId, channelId)
            .gt(VideoRecordDO::getEndTime, from)
            .lt(VideoRecordDO::getStartTime, to)
            .orderByAsc(VideoRecordDO::getStartTime)
            .orderByDesc(VideoRecordDO::getEndTime)
            .orderByAsc(VideoRecordDO::getId)
            .last("LIMIT " + Math.max(1, Math.min(33, limit))));
    }

    /** 某个节点上已录制的总字节；容量预算淘汰按它判断。 */
    default long sumFileSizeByNode(Long mediaServerId) {
        return selectObjs(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<VideoRecordDO>()
                .select("COALESCE(SUM(file_size), 0) AS total")
                // 逻辑删除条件由框架按 @TableLogic 自动追加；手写 eq("deleted", false) 在 PostgreSQL 上是 smallint = boolean，直接报错
                .eq("media_server_id", mediaServerId))
            .stream().findFirst()
            .map(value -> value instanceof Number n ? n.longValue() : 0L)
            .orElse(0L);
    }

    /** 某媒体节点上未收藏的录像，最旧的排前面，用于容量预算淘汰。 */
    default java.util.List<VideoRecordDO> selectOldestByNode(Long mediaServerId, int limit) {
        return selectList(new LambdaQueryWrapperX<VideoRecordDO>()
            .eq(VideoRecordDO::getMediaServerId, mediaServerId)
            .eq(VideoRecordDO::getCollected, false)
            .orderByAsc(VideoRecordDO::getStartTime)
            .last("LIMIT " + Math.max(1, Math.min(1000, limit))));
    }
}
