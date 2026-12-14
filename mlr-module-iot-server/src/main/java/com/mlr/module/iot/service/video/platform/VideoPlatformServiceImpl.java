package com.mlr.module.iot.service.video.platform;

import com.mlr.module.iot.service.video.VideoInsertGuard;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.platform.vo.VideoPlatformPageReqVO;
import com.mlr.module.iot.controller.admin.video.platform.vo.VideoPlatformSaveReqVO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.organization.VideoOrganizationDO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformChannelDO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformDO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformOrganizationDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.mediaserver.VideoMediaServerMapper;
import com.mlr.module.iot.dal.mysql.video.organization.VideoOrganizationMapper;
import com.mlr.module.iot.dal.mysql.video.platform.VideoPlatformChannelMapper;
import com.mlr.module.iot.dal.mysql.video.platform.VideoPlatformMapper;
import com.mlr.module.iot.dal.mysql.video.platform.VideoPlatformOrganizationMapper;

import jakarta.annotation.Resource;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * 级联平台配置与共享关系。
 *
 * <p>共享前在事务内锁定平台行，并逐个校验通道、组织属于当前租户且未删除：只校验主键存在不构成授权。
 */
@Service
@Validated
public class VideoPlatformServiceImpl implements VideoPlatformService {

    @Resource private VideoPlatformMapper platformMapper;
    @Resource private VideoPlatformChannelMapper platformChannelMapper;
    @Resource private VideoPlatformOrganizationMapper platformOrganizationMapper;
    @Resource private VideoChannelMapper channelMapper;
    @Resource private VideoOrganizationMapper organizationMapper;
    @Resource private VideoMediaServerMapper mediaServerMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createPlatform(VideoPlatformSaveReqVO req) {
        if (req.getId() != null) throw exception(INVALID_ARGUMENT);
        validate(req);
        VideoPlatformDO value = BeanUtils.toBean(req, VideoPlatformDO.class);
        value.setTenantId(TenantContextHolder.getRequiredTenantId());
        if (value.getServerGbDomain() == null || value.getServerGbDomain().isBlank())
            value.setServerGbDomain(req.getServerGbId().substring(0, 10));
        if (value.getPassword() != null && value.getPassword().isBlank()) value.setPassword(null);
        value.setOnline(false);
        try {
            platformMapper.insert(value);
        } catch (DuplicateKeyException ex) {
            throw exception(CODE_EXISTS);
        }
        return value.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePlatform(VideoPlatformSaveReqVO req) {
        VideoPlatformDO current = require(platformMapper.selectForUpdate(requireId(req.getId())));
        validate(req);
        VideoPlatformDO value = BeanUtils.toBean(req, VideoPlatformDO.class);
        value.setTenantId(current.getTenantId());
        if (value.getServerGbDomain() == null || value.getServerGbDomain().isBlank())
            value.setServerGbDomain(req.getServerGbId().substring(0, 10));
        if (value.getPassword() != null && value.getPassword().isBlank()) value.setPassword(null);
        // 运行态字段只能由级联运行链路写入，管理保存接口不得覆盖。
        value.setOnline(null);
        value.setLastRegisterTime(null);
        value.setLastKeepaliveTime(null);
        try {
            platformMapper.updateById(value);
        } catch (DuplicateKeyException ex) {
            throw exception(CODE_EXISTS);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deletePlatform(Long id) {
        require(platformMapper.selectForUpdate(requireId(id)));
        if (platformChannelMapper.countByPlatformId(id) > 0
                || platformOrganizationMapper.countByPlatformId(id) > 0)
            throw exception(PLATFORM_IN_USE);
        platformMapper.deleteById(id);
    }

    @Override
    public VideoPlatformDO getPlatform(Long id) {
        return require(platformMapper.selectById(requireId(id)));
    }

    @Override
    public PageResult<VideoPlatformDO> getPlatformPage(VideoPlatformPageReqVO req) {
        return platformMapper.selectPage(req);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void shareChannels(Long platformId, Collection<Long> channelIds) {
        VideoPlatformDO platform = require(platformMapper.selectForUpdate(requireId(platformId)));
        for (Long channelId : distinct(channelIds)) {
            VideoChannelDO channel = channelMapper.selectById(channelId);
            if (channel == null
                    || Boolean.TRUE.equals(channel.getDeleted())
                    || !Objects.equals(channel.getTenantId(), platform.getTenantId()))
                throw exception(CHANNEL_NOT_EXISTS);
            if (platformChannelMapper.selectOneByPlatformAndChannel(platformId, channelId) != null)
                continue;
            VideoPlatformChannelDO value = new VideoPlatformChannelDO();
            value.setTenantId(platform.getTenantId());
            value.setPlatformId(platformId);
            value.setChannelId(channelId);
            // 并发共享同一通道时按已共享处理。
            VideoInsertGuard.insertIgnoringDuplicate(() -> platformChannelMapper.insert(value));
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unshareChannels(Long platformId, Collection<Long> channelIds) {
        require(platformMapper.selectForUpdate(requireId(platformId)));
        for (Long channelId : distinct(channelIds)) {
            VideoPlatformChannelDO value =
                    platformChannelMapper.selectOneByPlatformAndChannel(platformId, channelId);
            if (value != null) platformChannelMapper.deleteById(value.getId());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void shareOrganizations(Long platformId, Collection<Long> organizationIds) {
        VideoPlatformDO platform = require(platformMapper.selectForUpdate(requireId(platformId)));
        for (Long organizationId : distinct(organizationIds)) {
            VideoOrganizationDO organization = organizationMapper.selectById(organizationId);
            if (organization == null
                    || Boolean.TRUE.equals(organization.getDeleted())
                    || !Objects.equals(organization.getTenantId(), platform.getTenantId()))
                throw exception(ORGANIZATION_NOT_EXISTS);
            boolean exists =
                    platformOrganizationMapper.selectByPlatformId(platformId).stream()
                            .anyMatch(item -> Objects.equals(item.getOrganizationId(), organizationId));
            if (exists) continue;
            VideoPlatformOrganizationDO value = new VideoPlatformOrganizationDO();
            value.setTenantId(platform.getTenantId());
            value.setPlatformId(platformId);
            value.setOrganizationId(organizationId);
            // 并发共享同一组织时按已共享处理。
            VideoInsertGuard.insertIgnoringDuplicate(() -> platformOrganizationMapper.insert(value));
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unshareOrganizations(Long platformId, Collection<Long> organizationIds) {
        require(platformMapper.selectForUpdate(requireId(platformId)));
        List<Long> targets = distinct(organizationIds);
        for (VideoPlatformOrganizationDO value :
                platformOrganizationMapper.selectByPlatformId(platformId))
            if (targets.contains(value.getOrganizationId()))
                platformOrganizationMapper.deleteById(value.getId());
    }

    @Override
    public List<VideoPlatformChannelDO> listSharedChannels(Long platformId) {
        require(platformMapper.selectById(requireId(platformId)));
        return platformChannelMapper.selectByPlatformId(platformId);
    }

    @Override
    public List<VideoPlatformOrganizationDO> listSharedOrganizations(Long platformId) {
        require(platformMapper.selectById(requireId(platformId)));
        return platformOrganizationMapper.selectByPlatformId(platformId);
    }

    @Override
    public List<VideoChannelDO> listSharedChannelDetails(Long platformId) {
        List<VideoPlatformChannelDO> relations = platformChannelMapper.selectByPlatformId(platformId);
        if (relations.isEmpty()) return List.of();
        List<Long> ids = relations.stream().map(VideoPlatformChannelDO::getChannelId).toList();
        return channelMapper.selectList(
                new LambdaQueryWrapperX<VideoChannelDO>().in(VideoChannelDO::getId, ids));
    }

    private void validate(VideoPlatformSaveReqVO req) {
        if (req.getMediaServerId() != null) {
            var node = mediaServerMapper.selectById(req.getMediaServerId());
            if (node == null
                    || Boolean.TRUE.equals(node.getDeleted())
                    || !Boolean.TRUE.equals(node.getEnabled()))
                throw exception(MEDIA_SERVER_NOT_EXISTS);
        }
        if (req.getServerGbDomain() != null
                && !req.getServerGbDomain().isBlank()
                && !req.getServerGbDomain().matches("[0-9]{1,10}")) throw exception(INVALID_ARGUMENT);
    }

    private List<Long> distinct(Collection<Long> values) {
        if (values == null || values.isEmpty()) throw exception(INVALID_ARGUMENT);
        List<Long> result = new ArrayList<>();
        for (Long value : values) {
            if (value == null || value <= 0) throw exception(INVALID_ARGUMENT);
            if (!result.contains(value)) result.add(value);
        }
        if (result.size() > 1000) throw exception(INVALID_ARGUMENT);
        return result;
    }

    private Long requireId(Long id) {
        if (id == null || id <= 0) throw exception(INVALID_ARGUMENT);
        return id;
    }

    private VideoPlatformDO require(VideoPlatformDO value) {
        if (value == null
                || Boolean.TRUE.equals(value.getDeleted())
                || !Objects.equals(value.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(PLATFORM_NOT_EXISTS);
        return value;
    }
}
