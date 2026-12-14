package com.mlr.module.iot.dal.mysql.video.source;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.controller.admin.video.source.vo.VideoStreamProxyPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamProxyDO;

import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** 拉流代理访问。 */
@Mapper
public interface VideoStreamProxyMapper extends BaseMapperX<VideoStreamProxyDO> {

    default PageResult<VideoStreamProxyDO> selectPage(VideoStreamProxyPageReqVO req) {
        return selectPage(
                req,
                new LambdaQueryWrapperX<VideoStreamProxyDO>()
                        .likeIfPresent(VideoStreamProxyDO::getName, req.getName())
                        .eqIfPresent(VideoStreamProxyDO::getApp, req.getApp())
                        .likeIfPresent(VideoStreamProxyDO::getStream, req.getStream())
                        .eqIfPresent(VideoStreamProxyDO::getEnabled, req.getEnabled())
                        .eqIfPresent(VideoStreamProxyDO::getPulling, req.getPulling())
                        .orderByDesc(VideoStreamProxyDO::getId));
    }

    /**
     * 按媒体流定位拉流代理。
     *
     * <p>媒体回调不带租户，调用方须在忽略租户的上下文里查询，再用查到的租户恢复可信上下文。
     */
    /** 统计当前租户的拉流代理；传 true 只数正在拉的。 */
    default Long countByPulling(Boolean pulling) {
        // 租户条件由框架拦截器统一追加，这里只表达业务筛选。
        LambdaQueryWrapperX<VideoStreamProxyDO> query = new LambdaQueryWrapperX<>();
        if (pulling != null) query.eq(VideoStreamProxyDO::getPulling, pulling);
        return selectCount(query);
    }

    default VideoStreamProxyDO selectByStream(String app, String stream) {
        return selectOne(
                new LambdaQueryWrapperX<VideoStreamProxyDO>()
                        .eq(VideoStreamProxyDO::getApp, app)
                        .eq(VideoStreamProxyDO::getStream, stream));
    }

    /** 启用且常驻拉流的代理，用于启动后恢复与巡检。 */
    default List<VideoStreamProxyDO> selectAlwaysOnList() {
        return selectList(
                new LambdaQueryWrapperX<VideoStreamProxyDO>()
                        .eq(VideoStreamProxyDO::getEnabled, true)
                        .eq(VideoStreamProxyDO::getPullOnDemand, false));
    }
}
