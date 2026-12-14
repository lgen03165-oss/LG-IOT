package com.mlr.module.iot.dal.mysql.video.recordplan;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.dal.dataobject.video.recordplan.VideoRecordPlanDO;
import org.apache.ibatis.annotations.Mapper;
import java.util.List;
import com.mlr.module.iot.controller.admin.video.recordplan.vo.VideoRecordPlanPageReqVO;
import com.mlr.framework.common.pojo.PageResult;

/** 视频录像计划访问；框架自动附加租户与逻辑删除条件。 */
@Mapper
public interface VideoRecordPlanMapper extends BaseMapperX<VideoRecordPlanDO> {
    default VideoRecordPlanDO selectForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<VideoRecordPlanDO>().eq(VideoRecordPlanDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId()).eq(VideoRecordPlanDO::getId, id).last("FOR UPDATE"));
    }
    default PageResult<VideoRecordPlanDO> selectPage(VideoRecordPlanPageReqVO req) {
        return selectPage(req, new LambdaQueryWrapperX<VideoRecordPlanDO>().eq(VideoRecordPlanDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId()).likeIfPresent(VideoRecordPlanDO::getName, req.getName()).orderByDesc(VideoRecordPlanDO::getId));
    }
}
