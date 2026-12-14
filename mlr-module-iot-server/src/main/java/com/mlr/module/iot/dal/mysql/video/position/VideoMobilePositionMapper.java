package com.mlr.module.iot.dal.mysql.video.position;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.controller.admin.video.position.vo.VideoMobilePositionPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.position.VideoMobilePositionDO;

import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
import java.util.List;

/** 移动位置轨迹访问。 */
@Mapper
public interface VideoMobilePositionMapper extends BaseMapperX<VideoMobilePositionDO> {

    /** 分页查询轨迹。 */
    default PageResult<VideoMobilePositionDO> selectPage(VideoMobilePositionPageReqVO req) {
        return selectPage(
                req,
                new LambdaQueryWrapperX<VideoMobilePositionDO>()
                        .eqIfPresent(VideoMobilePositionDO::getDeviceId, req.getDeviceId())
                        .eqIfPresent(VideoMobilePositionDO::getChannelId, req.getChannelId())
                        .betweenIfPresent(VideoMobilePositionDO::getReportTime, req.getReportTime())
                        .orderByDesc(VideoMobilePositionDO::getReportTime)
                        .orderByDesc(VideoMobilePositionDO::getId));
    }

    /** 按时间升序读取一段轨迹，用于地图回放。 */
    default List<VideoMobilePositionDO> selectTrack(
            Long channelId, LocalDateTime start, LocalDateTime end, int limit) {
        return selectList(
                new LambdaQueryWrapperX<VideoMobilePositionDO>()
                        .eq(VideoMobilePositionDO::getChannelId, channelId)
                        .ge(VideoMobilePositionDO::getReportTime, start)
                        .le(VideoMobilePositionDO::getReportTime, end)
                        .orderByAsc(VideoMobilePositionDO::getReportTime)
                        .last("LIMIT " + Math.max(1, Math.min(limit, 20000))));
    }

    /** 删除指定时间之前的轨迹，保留期清理使用；返回删除条数。 */
    default int deleteBefore(LocalDateTime deadline, int limit) {
        return delete(
                new LambdaQueryWrapperX<VideoMobilePositionDO>()
                        .lt(VideoMobilePositionDO::getReportTime, deadline)
                        .last("LIMIT " + Math.max(1, Math.min(limit, 10000))));
    }
}
