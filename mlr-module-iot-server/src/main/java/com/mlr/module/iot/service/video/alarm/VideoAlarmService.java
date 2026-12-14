package com.mlr.module.iot.service.video.alarm;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmPlaybackRespVO;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO;

import java.util.Map;

/** 视频告警：设备上报写入，页面查询与处置，按保留期清理。 */
public interface VideoAlarmService {

    /**
     * 记录一条设备上报告警。
     *
     * @param deviceId 视频设备主键
     * @param channelId 视频通道主键，设备级告警为空
     * @param sourceChannelCode 报文中的通道编码，保留原值
     * @param payload 报文原字段，字段名为国标原名
     * @return 新增或重送记录主键，开关关闭时返回空
     */
    Long recordDeviceAlarm(
            Long deviceId, Long channelId, String sourceChannelCode, Map<String, String> payload);

    /** 分页查询告警。 */
    PageResult<VideoAlarmDO> page(VideoAlarmPageReqVO req);

    /** 查看告警详情。 */
    VideoAlarmDO get(Long id);

    /** 标记处置。 */
    void handle(Long id, String remark);

    /** 删除一条告警（逻辑删除）。 */
    void delete(Long id);

    /** 仅供定时任务调用，按租户保留策略分批逻辑删除到期告警。 */
    int cleanup(int defaultDays, int limit);

    /** 按当前租户的前后秒数计算告警窗口，交叉校验通道和录像数据范围。 */
    VideoAlarmPlaybackRespVO playback(Long id);
}
