package com.mlr.module.iot.service.video.position;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.position.vo.VideoMobilePositionPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.position.VideoMobilePositionDO;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 移动位置：设备上报写入轨迹并回填通道当前坐标，页面查询轨迹。 */
public interface VideoMobilePositionService {

    /**
     * 记录一条设备上报位置，并把坐标回填到对应通道。
     *
     * @param deviceId 视频设备主键
     * @param channelId 视频通道主键，设备级位置为空
     * @param sourceChannelCode 报文中的通道编码
     * @param payload 报文原字段
     * @return 新增记录主键，坐标无效时返回空
     */
    Long recordDevicePosition(
            Long deviceId, Long channelId, String sourceChannelCode, Map<String, String> payload);

    /** 仅用于已关联的查询应答，来源记为查询，不能由主动上报调用。 */
    Long recordQueryPosition(
            Long deviceId, Long channelId, String sourceChannelCode, Map<String, String> payload);

    /** 分页查询轨迹。 */
    PageResult<VideoMobilePositionDO> page(VideoMobilePositionPageReqVO req);

    /** 读取一段轨迹，按时间升序。 */
    List<VideoMobilePositionDO> track(Long channelId, LocalDateTime start, LocalDateTime end);

    /** 清理保留期之前的轨迹，返回删除条数。 */
    int cleanup(LocalDateTime deadline, int limit);
}
