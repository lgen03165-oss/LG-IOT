package com.mlr.module.iot.dal.mysql.video.mediaserver;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;

import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
import java.util.List;

/** 媒体节点访问。节点为平台共享资源，查询不带租户条件，由平台管理接口控制写入。 */
@Mapper
public interface VideoMediaServerMapper extends BaseMapperX<VideoMediaServerDO> {

    /** 在当前事务中锁定活动节点；关联创建与节点删除共用此锁。 */
    default VideoMediaServerDO selectForUpdate(Long id) {
        return selectOne(
                new LambdaQueryWrapperX<VideoMediaServerDO>()
                        .eq(VideoMediaServerDO::getId, id)
                        .last("FOR UPDATE"));
    }

    /** 按节点编码读取活动节点，媒体回调据此核对来源。 */
    default VideoMediaServerDO selectByNodeCode(String nodeCode) {
        return selectOne(
                new LambdaQueryWrapperX<VideoMediaServerDO>()
                        .eq(VideoMediaServerDO::getNodeCode, nodeCode));
    }

    /** 读取全部启用节点，按默认节点优先、主键升序排列，供选择策略使用。 */
    default List<VideoMediaServerDO> selectEnabledList() {
        return selectList(
                new LambdaQueryWrapperX<VideoMediaServerDO>()
                        .eq(VideoMediaServerDO::getEnabled, true)
                        .orderByDesc(VideoMediaServerDO::getDefaultNode)
                        .orderByAsc(VideoMediaServerDO::getId));
    }

    /** 读取心跳超期的在线节点，用于判定掉线。 */
    default List<VideoMediaServerDO> selectOnlineExpired(LocalDateTime deadline) {
        return selectList(
                new LambdaQueryWrapperX<VideoMediaServerDO>()
                        .eq(VideoMediaServerDO::getOnline, true)
                        .and(
                                wrapper ->
                                        wrapper.isNull(VideoMediaServerDO::getLastHeartbeatTime)
                                                .or()
                                                .lt(
                                                        VideoMediaServerDO::getLastHeartbeatTime,
                                                        deadline)));
    }

    /** 分页读取活动节点。 */
    default PageResult<VideoMediaServerDO> selectPage(VideoMediaServerPageReqVO req) {
        return selectPage(
                req,
                new LambdaQueryWrapperX<VideoMediaServerDO>()
                        .likeIfPresent(VideoMediaServerDO::getName, req.getName())
                        .eqIfPresent(VideoMediaServerDO::getOnline, req.getOnline())
                        .likeIfPresent(VideoMediaServerDO::getNodeCode, req.getNodeCode())
                        .eqIfPresent(VideoMediaServerDO::getEnabled, req.getEnabled())
                        .orderByDesc(VideoMediaServerDO::getId));
    }
}
