package com.mlr.module.iot.service.video.mediaserver;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerPageReqVO;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerSaveReqVO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;

import jakarta.validation.Valid;

import java.util.List;

/**
 * 媒体节点管理。节点是平台共享基础设施，写操作只开放给平台管理员；
 * 租户侧只读取可用节点列表用于设备绑定，且响应不含密钥。
 */
public interface VideoMediaServerService {

    /** 创建节点配置。 */
    Long createMediaServer(@Valid VideoMediaServerSaveReqVO req);

    /** 更新节点配置，运行态字段不可写。 */
    void updateMediaServer(@Valid VideoMediaServerSaveReqVO req);

    /** 无活动引用时逻辑删除节点配置。 */
    void deleteMediaServer(Long id);

    /** 读取活动节点，不存在或已删除时抛业务异常。 */
    VideoMediaServerDO getMediaServer(Long id);

    /** 按节点编码读取活动节点，媒体回调核对来源时使用；不存在返回 null。 */
    VideoMediaServerDO getMediaServerByNodeCode(String nodeCode);

    /** 分页查询节点。 */
    PageResult<VideoMediaServerDO> getMediaServerPage(VideoMediaServerPageReqVO req);

    /** 读取全部启用节点，默认节点在前。 */
    List<VideoMediaServerDO> getEnabledMediaServers();

    /**
     * 选择可用节点：优先设备指定节点，其次默认节点，再次任一在线且启用的节点。
     *
     * @param preferredId 设备上登记的节点主键，可为空
     * @return 可用节点；没有可用节点时抛业务异常
     */
    VideoMediaServerDO chooseMediaServer(Long preferredId);

    /** 媒体节点心跳：置为在线并记录心跳时间。 */
    void markOnline(Long id);

    /** 心跳超期的节点置为离线，返回本次被置为离线的节点主键。 */
    List<Long> markExpiredOffline(int toleranceMultiplier, int defaultAliveIntervalSeconds);
}
