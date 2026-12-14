package com.mlr.module.iot.dal.mysql.access;

import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.dal.dataobject.access.IotAccessReleaseDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** 在同一接入网关范围内查询发布和回滚记录。 */
@Mapper
public interface IotAccessReleaseMapper extends BaseMapperX<IotAccessReleaseDO> {

    /** 返回最近 30 次发布元数据，大字段仅在单项详情读取。 */
    default List<IotAccessReleaseDO> selectRecent(Long gatewayId) {
        return selectList(new LambdaQueryWrapperX<IotAccessReleaseDO>()
                .select(IotAccessReleaseDO::getId, IotAccessReleaseDO::getGatewayId,
                        IotAccessReleaseDO::getCreateTime)
                .eq(IotAccessReleaseDO::getGatewayId, gatewayId)
                .orderByDesc(IotAccessReleaseDO::getId).last("LIMIT 30"));
    }
}
