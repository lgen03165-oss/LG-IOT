package com.mlr.module.iot.dal.mysql.video.organization;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.dal.dataobject.video.organization.VideoOrganizationDO;
import org.apache.ibatis.annotations.Mapper;
import java.util.List;
import com.mlr.module.iot.controller.admin.video.organization.vo.VideoOrganizationPageReqVO;
import com.mlr.framework.common.pojo.PageResult;

/** 视频组织访问；框架自动附加租户与逻辑删除条件。 */
@Mapper
public interface VideoOrganizationMapper extends BaseMapperX<VideoOrganizationDO> {
    default VideoOrganizationDO selectForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<VideoOrganizationDO>().eq(VideoOrganizationDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId()).eq(VideoOrganizationDO::getId, id).last("FOR UPDATE"));
    }
    default PageResult<VideoOrganizationDO> selectPage(VideoOrganizationPageReqVO req) {
        return selectPage(req, new LambdaQueryWrapperX<VideoOrganizationDO>().eq(VideoOrganizationDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId()).likeIfPresent(VideoOrganizationDO::getName, req.getName()).eqIfPresent(VideoOrganizationDO::getKind, req.getKind()).orderByDesc(VideoOrganizationDO::getId));
    }
    /** 按主键顺序锁住当前租户活动组织树，所有组织写入口共用同一加锁顺序。 */
    default List<VideoOrganizationDO> lockTenantTree() {
        return selectList(new LambdaQueryWrapperX<VideoOrganizationDO>().eq(VideoOrganizationDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId()).orderByAsc(VideoOrganizationDO::getId).last("FOR UPDATE"));
    }
    /** 直接子节点，用于树的逐层展开。 */
    default List<VideoOrganizationDO> selectChildren(String kind, Long parentId) {
        LambdaQueryWrapperX<VideoOrganizationDO> query = new LambdaQueryWrapperX<VideoOrganizationDO>()
            .eq(VideoOrganizationDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId())
            .eq(VideoOrganizationDO::getKind, kind);
        if (parentId == null) query.isNull(VideoOrganizationDO::getParentId);
        else query.eq(VideoOrganizationDO::getParentId, parentId);
        return selectList(query.orderByAsc(VideoOrganizationDO::getSort, VideoOrganizationDO::getId));
    }

    /** 按编码查同租户同类型节点；编码在租户内唯一。 */
    default VideoOrganizationDO selectByCode(String kind, String code) {
        return selectOne(new LambdaQueryWrapperX<VideoOrganizationDO>()
            .eq(VideoOrganizationDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId())
            .eq(VideoOrganizationDO::getKind, kind)
            .eq(VideoOrganizationDO::getCode, code));
    }

    default Long countByParentId(Long id) { return selectCount(new LambdaQueryWrapperX<VideoOrganizationDO>().eq(VideoOrganizationDO::getParentId, id).eq(VideoOrganizationDO::getTenantId, com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId())); }
}
