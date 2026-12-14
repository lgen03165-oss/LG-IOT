package com.mlr.module.iot.dal.mysql.access;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessPageReqVO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessNetworkDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** 按当前租户和登录部门读取网络组件。 */
@Mapper
public interface IotAccessNetworkMapper extends BaseMapperX<IotAccessNetworkDO> {

    /** 使用同一权限范围计算分页总数和结果。 */
    default PageResult<IotAccessNetworkDO> selectPage(IotAccessPageReqVO req) {
        return selectPage(req, new LambdaQueryWrapperX<IotAccessNetworkDO>()
                .likeIfPresent(IotAccessNetworkDO::getName, req.getName()).orderByDesc(IotAccessNetworkDO::getId));
    }

    /** 按名称返回配置选择项。 */
    default List<IotAccessNetworkDO> selectOptions() {
        return selectList(new LambdaQueryWrapperX<IotAccessNetworkDO>().orderByAsc(IotAccessNetworkDO::getName));
    }
}
