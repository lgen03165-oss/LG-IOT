package com.mlr.module.iot.dal.mysql.access;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessPageReqVO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessGatewayDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** 按当前租户和登录部门读取接入网关。 */
@Mapper
public interface IotAccessGatewayMapper extends BaseMapperX<IotAccessGatewayDO> {

    /** 使用同一权限范围计算分页总数和结果。 */
    default PageResult<IotAccessGatewayDO> selectPage(IotAccessPageReqVO req) {
        return selectPage(req, new LambdaQueryWrapperX<IotAccessGatewayDO>()
                .likeIfPresent(IotAccessGatewayDO::getName, req.getName()).orderByDesc(IotAccessGatewayDO::getId));
    }

    /** 按名称返回配置选择项。 */
    default List<IotAccessGatewayDO> selectOptions() {
        return selectList(new LambdaQueryWrapperX<IotAccessGatewayDO>().orderByAsc(IotAccessGatewayDO::getName));
    }
}
