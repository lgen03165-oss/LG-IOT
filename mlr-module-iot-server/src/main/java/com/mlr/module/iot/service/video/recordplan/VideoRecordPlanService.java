package com.mlr.module.iot.service.video.recordplan;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.dal.dataobject.video.recordplan.VideoRecordPlanDO;
import com.mlr.module.iot.controller.admin.video.recordplan.vo.*;
import java.util.List;
/** 录像计划业务接口。 */
public interface VideoRecordPlanService {
    VideoRecordPlanDO get(Long id);
    /**
     * 通道与录像计划的关联。
     *
     * <p>支持整体关联、整体解除与按通道或设备批量设置；一个通道同一时间只归属一个计划。
     *
     * @return 实际改动的通道数
     */
    int link(VideoRecordPlanLinkReqVO req);

    /**
     * 配计划时挑通道用的分页。
     *
     * <p>{@code hasLink} 为真只看已经关联到该计划的，为假只看还没关联任何计划的，
     * 不传则两类都给。
     */
    PageResult<com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO> channelPage(
            Long planId, Boolean hasLink,
            com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelPageReqVO req);

    PageResult<VideoRecordPlanDO> page(VideoRecordPlanPageReqVO req);
    Long create(VideoRecordPlanSaveReqVO req);
    void update(VideoRecordPlanSaveReqVO req);
    void delete(Long id);
    VideoRecordPlanRespVO detail(Long id);
    List<VideoRecordPlanDO> simpleList();
}
