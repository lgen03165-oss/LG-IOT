package com.mlr.module.iot.dal.mysql.access;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessPageReqVO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessProtocolDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** 按当前租户和登录部门读取协议版本。 */
@Mapper
public interface IotAccessProtocolMapper extends BaseMapperX<IotAccessProtocolDO> {

    /** 使用同一权限范围计算分页总数和结果。 */
    default PageResult<IotAccessProtocolDO> selectPage(IotAccessPageReqVO req) {
        return selectPage(req, new LambdaQueryWrapperX<IotAccessProtocolDO>()
                .likeIfPresent(IotAccessProtocolDO::getName, req.getName()).orderByDesc(IotAccessProtocolDO::getId));
    }

    /** 按名称返回配置选择项。 */
    default List<IotAccessProtocolDO> selectOptions() {
        return selectList(new LambdaQueryWrapperX<IotAccessProtocolDO>().orderByAsc(IotAccessProtocolDO::getName));
    }
}
