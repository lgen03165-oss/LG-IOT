package com.mlr.module.iot.service.video.device;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.device.vo.*;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import jakarta.validation.Valid;
/** 视频设备基础管理，不执行设备或媒体网络操作。 */
public interface VideoDeviceService {
    /** 创建当前租户配置。 */
    Long createDevice(@Valid VideoDeviceSaveReqVO req);
    /** 更新配置，运行字段不可写。 */
    void updateDevice(@Valid VideoDeviceSaveReqVO req);
    /** 无活动引用时逻辑删除配置。 */
    void deleteDevice(Long id);
    /** 获取当前租户活动对象。 */
    VideoDeviceDO getDevice(Long id);
    /** 分页查询当前租户对象。 */
    PageResult<VideoDeviceDO> getDevicePage(VideoDevicePageReqVO req);

    /** 统计指定设备下当前数据范围内的通道，调用入口负责校验通道查询权限。 */
    /** 单独修改设备媒体传输，保留注册及其他档案配置。 */
    void updateStreamMode(Long id, String mode);

    /** 修改一类订阅期望配置，由订阅任务下发并记录设备回执。 */
    void updateSubscription(Long id, String kind, boolean enabled);

    java.util.Map<Long, Long> countVisibleChannels(java.util.List<Long> deviceIds);
}
