package com.mlr.module.iot.dal.mysql.video.recordplan;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.dal.dataobject.video.recordplan.VideoRecordPlanSlotDO;
import org.apache.ibatis.annotations.Mapper;
import java.util.List;

/** 视频录像计划时段访问；框架自动附加租户与逻辑删除条件。 */
@Mapper
public interface VideoRecordPlanSlotMapper extends BaseMapperX<VideoRecordPlanSlotDO> {
    default VideoRecordPlanSlotDO selectForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<VideoRecordPlanSlotDO>().eq(VideoRecordPlanSlotDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId()).eq(VideoRecordPlanSlotDO::getId, id).last("FOR UPDATE"));
    }
    default List<VideoRecordPlanSlotDO> selectByPlanId(Long id) {
        return selectList(new LambdaQueryWrapperX<VideoRecordPlanSlotDO>().eq(VideoRecordPlanSlotDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId()).eq(VideoRecordPlanSlotDO::getPlanId, id)
                .orderByAsc(VideoRecordPlanSlotDO::getWeekDay, VideoRecordPlanSlotDO::getStartMinute));
    }
    default int deleteByPlanId(Long id) { return delete(new LambdaQueryWrapperX<VideoRecordPlanSlotDO>().eq(VideoRecordPlanSlotDO::getPlanId, id).eq(VideoRecordPlanSlotDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId())); }
}
