package com.mlr.module.iot.service.video.platform;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.platform.vo.VideoPlatformPageReqVO;
import com.mlr.module.iot.controller.admin.video.platform.vo.VideoPlatformSaveReqVO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformChannelDO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformDO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformOrganizationDO;

import jakarta.validation.Valid;

import java.util.Collection;
import java.util.List;

/**
 * 国标级联：本平台作为下级向上级平台注册，并把选定通道共享上去。
 *
 * <p>共享关系限定在同一租户内：只能把本租户的通道与组织共享给本租户配置的上级平台。
 */
public interface VideoPlatformService {

    /** 创建上级平台配置。 */
    Long createPlatform(@Valid VideoPlatformSaveReqVO req);

    /** 修改上级平台配置；运行态字段不可写，密码留空保留原值。 */
    void updatePlatform(@Valid VideoPlatformSaveReqVO req);

    /** 删除上级平台配置；仍有共享资源时拒绝。 */
    void deletePlatform(Long id);

    /** 读取上级平台配置。 */
    VideoPlatformDO getPlatform(Long id);

    /** 分页查询上级平台。 */
    PageResult<VideoPlatformDO> getPlatformPage(VideoPlatformPageReqVO req);

    /** 共享通道给上级平台；已共享的忽略。 */
    void shareChannels(Long platformId, Collection<Long> channelIds);

    /** 取消共享通道。 */
    void unshareChannels(Long platformId, Collection<Long> channelIds);

    /** 共享分组或区域给上级平台。 */
    void shareOrganizations(Long platformId, Collection<Long> organizationIds);

    /** 取消共享分组或区域。 */
    void unshareOrganizations(Long platformId, Collection<Long> organizationIds);

    /** 读取平台的共享通道关系。 */
    List<VideoPlatformChannelDO> listSharedChannels(Long platformId);

    /** 读取平台的共享组织关系。 */
    List<VideoPlatformOrganizationDO> listSharedOrganizations(Long platformId);

    /** 读取平台共享的通道明细，供目录应答使用。 */
    List<VideoChannelDO> listSharedChannelDetails(Long platformId);
}
