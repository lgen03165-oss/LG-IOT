package com.mlr.module.iot.dal.mysql.video.platform;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.controller.admin.video.platform.vo.VideoPlatformPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformDO;

import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** 上级平台访问；租户条件由框架拦截器附加，跨租户读取须显式忽略租户。 */
@Mapper
public interface VideoPlatformMapper extends BaseMapperX<VideoPlatformDO> {

    /** 事务内锁定平台行，避免共享关系变更与删除并发产生孤儿。 */
    default VideoPlatformDO selectForUpdate(Long id) {
        return selectOne(
                new LambdaQueryWrapperX<VideoPlatformDO>()
                        .eq(VideoPlatformDO::getId, id)
                        .last("FOR UPDATE"));
    }

    /** 按上级平台国标编码读取，用于识别上级发来的请求归属。 */
    default VideoPlatformDO selectByServerGbId(String serverGbId) {
        return selectOne(
                new LambdaQueryWrapperX<VideoPlatformDO>()
                        .eq(VideoPlatformDO::getServerGbId, serverGbId));
    }

    /** 读取全部启用的级联平台，注册与保活任务使用。 */
    default List<VideoPlatformDO> selectEnabledList() {
        return selectList(
                new LambdaQueryWrapperX<VideoPlatformDO>().eq(VideoPlatformDO::getEnabled, true));
    }

    default PageResult<VideoPlatformDO> selectPage(VideoPlatformPageReqVO req) {
        return selectPage(
                req,
                new LambdaQueryWrapperX<VideoPlatformDO>()
                        .likeIfPresent(VideoPlatformDO::getName, req.getName())
                        .likeIfPresent(VideoPlatformDO::getServerGbId, req.getServerGbId())
                        .eqIfPresent(VideoPlatformDO::getEnabled, req.getEnabled())
                        .eqIfPresent(VideoPlatformDO::getOnline, req.getOnline())
                        .orderByDesc(VideoPlatformDO::getId));
    }
}
