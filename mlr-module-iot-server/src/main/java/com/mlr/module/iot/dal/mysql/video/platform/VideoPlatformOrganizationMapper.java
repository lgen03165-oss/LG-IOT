package com.mlr.module.iot.dal.mysql.video.platform;

import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformOrganizationDO;

import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** 共享分组与区域关系访问。 */
@Mapper
public interface VideoPlatformOrganizationMapper extends BaseMapperX<VideoPlatformOrganizationDO> {

    default List<VideoPlatformOrganizationDO> selectByPlatformId(Long platformId) {
        return selectList(
                new LambdaQueryWrapperX<VideoPlatformOrganizationDO>()
                        .eq(VideoPlatformOrganizationDO::getPlatformId, platformId)
                        .orderByAsc(VideoPlatformOrganizationDO::getId));
    }

    default Long countByPlatformId(Long platformId) {
        return selectCount(
                new LambdaQueryWrapperX<VideoPlatformOrganizationDO>()
                        .eq(VideoPlatformOrganizationDO::getPlatformId, platformId));
    }

    default Long countByOrganizationId(Long organizationId) {
        return selectCount(
                new LambdaQueryWrapperX<VideoPlatformOrganizationDO>()
                        .eq(VideoPlatformOrganizationDO::getOrganizationId, organizationId));
    }
}
