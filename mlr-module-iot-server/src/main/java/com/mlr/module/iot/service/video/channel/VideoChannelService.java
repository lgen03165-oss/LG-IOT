package com.mlr.module.iot.service.video.channel;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.channel.vo.*;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import jakarta.validation.Valid;
/** 视频通道基础管理，不执行设备或媒体网络操作。 */
public interface VideoChannelService {
    /** 创建当前租户配置。 */
    Long createChannel(@Valid VideoChannelSaveReqVO req);
    /** 更新配置，运行字段不可写。 */
    void updateChannel(@Valid VideoChannelSaveReqVO req);

    /** 重新绑定现有国标通道。编码冲突时保留双方记录。 */
    void bindGb(@Valid VideoChannelGbBindingReqVO req);
    /** 无活动引用时逻辑删除配置。 */
    void deleteChannel(Long id);
    /** 获取当前租户活动对象。 */
    VideoChannelDO getChannel(Long id);
    /** 分页查询当前租户对象。 */
    PageResult<VideoChannelDO> getChannelPage(VideoChannelPageReqVO req);

    /** 子目录通道：按上级目录编码查询，用于目录树展开。 */
    java.util.List<VideoChannelDO> getChildren(String parentCode);

    /** 仅修改通道的音频开关。 */
    void updateAudio(Long id, boolean enabled);

    /** 批量设置设备下当前账号可见通道的码流类型。 */
    int updateDeviceStreamIdentification(Long deviceId, String streamIdentification);

    /** 批量设置码流类型；传空值表示重置为设备默认。 */
    void updateStreamIdentification(java.util.List<Long> ids, String streamIdentification);

    /** 编辑统一通道的对外覆盖值；只改覆盖层，不动设备上报的原值。 */
    void updateOverride(@Valid VideoChannelOverrideReqVO req);

    /** 重置统一通道的对外覆盖值，回退到设备上报值。 */
    void resetOverride(Long id, java.util.Set<String> fields);

    /** 挂接异常的通道：挂接指向的组织已经不在了。 */
    java.util.List<VideoChannelDO> getBrokenMounts(String kind);

    /** 清理挂接异常：把指向已不存在组织的挂接置空。 */
    int cleanBrokenMounts(String kind);

    /** 当前租户的设备与通道数量概览。 */
    java.util.Map<String, Long> statistics();

    /** 按中心编码、行业、类型、网络标识生成下一个可用的 20 位国标编码。 */
    String nextGbCode(String centerCode, String industry, String deviceType, String network);
}
