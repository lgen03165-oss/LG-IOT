package com.mlr.module.iot.dal.mysql.video.source;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.controller.admin.video.source.vo.VideoStreamPushPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamPushDO;

import org.apache.ibatis.annotations.Mapper;

/** 外部推流来源访问。 */
@Mapper
public interface VideoStreamPushMapper extends BaseMapperX<VideoStreamPushDO> {

    default PageResult<VideoStreamPushDO> selectPage(VideoStreamPushPageReqVO req) {
        return selectPage(
                req,
                new LambdaQueryWrapperX<VideoStreamPushDO>()
                        .likeIfPresent(VideoStreamPushDO::getName, req.getName())
                        .eqIfPresent(VideoStreamPushDO::getApp, req.getApp())
                        .likeIfPresent(VideoStreamPushDO::getStream, req.getStream())
                        .eqIfPresent(VideoStreamPushDO::getPushing, req.getPushing())
                        .orderByDesc(VideoStreamPushDO::getId));
    }

    /**
     * 按媒体流定位推流来源。
     *
     * <p>媒体回调不带租户，调用方须在忽略租户的上下文里查询，再用查到的租户恢复可信上下文。
     */
    /** 统计当前租户的推流；传 true 只数正在推的。 */
    default Long countByPushing(Boolean pushing) {
        // 租户条件由框架拦截器统一追加，这里只表达业务筛选。
        LambdaQueryWrapperX<VideoStreamPushDO> query = new LambdaQueryWrapperX<>();
        if (pushing != null) query.eq(VideoStreamPushDO::getPushing, pushing);
        return selectCount(query);
    }

    default VideoStreamPushDO selectByStream(String app, String stream) {
        return selectOne(
                new LambdaQueryWrapperX<VideoStreamPushDO>()
                        .eq(VideoStreamPushDO::getApp, app)
                        .eq(VideoStreamPushDO::getStream, stream));
    }
}
