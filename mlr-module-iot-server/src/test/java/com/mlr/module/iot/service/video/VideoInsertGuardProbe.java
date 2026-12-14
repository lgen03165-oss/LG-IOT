package com.mlr.module.iot.service.video;

import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.dal.dataobject.video.organization.VideoOrganizationDO;
import com.mlr.module.iot.dal.mysql.video.organization.VideoOrganizationMapper;
import jakarta.annotation.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 真实数据库测试用探针：在一个注解事务里先插入、再撞一次唯一约束、再执行后续语句，
 * 用来证明 {@link VideoInsertGuard} 在 PostgreSQL 下能让事务继续可用。
 */
@Component
public class VideoInsertGuardProbe {

    @Resource
    private VideoOrganizationMapper organizationMapper;

    /** @return 撞约束之后再查一次同编码的活动记录数 */
    @Transactional(rollbackFor = Exception.class)
    public long insertDuplicateThenQuery(boolean guarded, String code) {
        organizationMapper.insert(organization(code));
        if (guarded) {
            if (VideoInsertGuard.insertIgnoringDuplicate(() -> organizationMapper.insert(organization(code)))) {
                throw new IllegalStateException("唯一约束未生效，重复插入竟然成功");
            }
        } else {
            try {
                organizationMapper.insert(organization(code));
            } catch (DuplicateKeyException ignored) {
                // 对照组：只吞异常、不回滚到保存点
            }
        }
        return organizationMapper.selectCount(new LambdaQueryWrapperX<VideoOrganizationDO>()
                .eq(VideoOrganizationDO::getKind, "GROUP")
                .eq(VideoOrganizationDO::getCode, code));
    }

    private static VideoOrganizationDO organization(String code) {
        VideoOrganizationDO row = new VideoOrganizationDO();
        row.setKind("GROUP");
        row.setCode(code);
        row.setName(code);
        row.setSort(0);
        row.setTenantId(com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId());
        return row;
    }

}
