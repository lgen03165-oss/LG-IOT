package com.mlr.module.iot.service.video.device;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.enums.video.*;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DuplicateKeyException;
import java.util.Objects;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;
import com.mlr.module.iot.controller.admin.video.device.vo.*;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.mysql.video.mediaserver.VideoMediaServerMapper;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
/** 视频设备配置服务，事务内校验归属、活动引用及唯一约束。 */
@Service
@Validated
public class VideoDeviceServiceImpl implements VideoDeviceService {
    @Resource private VideoDeviceMapper deviceMapper;
    @Resource private VideoChannelMapper channelMapper;
    @Resource private VideoMediaServerMapper mediaServerMapper;
    /** 新增视频设备配置。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createDevice(VideoDeviceSaveReqVO req) {
        if (req.getId() != null) throw exception(INVALID_ARGUMENT);
        validate(req);
        lockParents(req);
        VideoDeviceDO value = BeanUtils.toBean(req, VideoDeviceDO.class);
        value.setTenantId(TenantContextHolder.getRequiredTenantId());
        if (value.getSipPassword() != null && value.getSipPassword().isBlank()) value.setSipPassword(null);
        // 后台建档以登录账号所属部门为准，设备上报不接收部门归属。
        value.setDeptId(com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserDeptId());
        try { deviceMapper.insert(value); }
        catch (DuplicateKeyException ex) { throw exception(CODE_EXISTS); }
        return value.getId();
    }
    /** 修改视频设备配置。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateDevice(VideoDeviceSaveReqVO req) {
        require(deviceMapper.selectForUpdate(requireId(req.getId())));
        validate(req);
        lockParents(req);
        VideoDeviceDO value = BeanUtils.toBean(req, VideoDeviceDO.class);
        value.setTenantId(TenantContextHolder.getRequiredTenantId());
        if (value.getSipPassword() != null && value.getSipPassword().isBlank()) value.setSipPassword(null);
        try { deviceMapper.updateById(value); }
        catch (DuplicateKeyException ex) { throw exception(CODE_EXISTS); }
    }
    /** 行内只更新媒体传输，不修改 SIP 信令协议。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateStreamMode(Long id, String mode) {
        if (!java.util.Set.of("UDP", "TCP-ACTIVE", "TCP-PASSIVE").contains(mode)) throw exception(INVALID_ARGUMENT);
        require(deviceMapper.selectForUpdate(requireId(id)));
        deviceMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<VideoDeviceDO>()
                .eq(VideoDeviceDO::getId, id).set(VideoDeviceDO::getStreamMode, mode));
    }

    /** 保存期望值，只有设备 SIP 回执才能改变订阅到期时间。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSubscription(Long id, String kind, boolean enabled) {
        VideoDeviceDO device = require(deviceMapper.selectForUpdate(requireId(id)));
        if (!Boolean.TRUE.equals(device.getOnline())) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        int cycle = enabled ? 60 : 0;
        var update = new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<VideoDeviceDO>()
                .eq(VideoDeviceDO::getId, id);
        switch (kind) {
            case "catalog" -> update.set(VideoDeviceDO::getCatalogSubscribeInterval, cycle);
            case "position" -> {
                update.set(VideoDeviceDO::getMobilePositionSubscribeInterval, cycle);
                if (enabled && device.getMobilePositionInterval() == null)
                    update.set(VideoDeviceDO::getMobilePositionInterval, 5);
            }
            case "alarm" -> update.set(VideoDeviceDO::getAlarmSubscribeInterval, cycle);
            default -> throw exception(INVALID_ARGUMENT);
        }
        deviceMapper.update(null, update);
    }

    /** 锁定父对象后检查活动引用，与子对象创建使用相同行锁。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteDevice(Long id) {
        require(deviceMapper.selectForUpdate(requireId(id)));
        if (channelMapper.countByDeviceId(id) > 0) throw exception(DEVICE_IN_USE);
        deviceMapper.deleteById(id);
    }
    /** 获取当前租户详情，外部接口通过响应对象剔除密钥。 */
    @Override
    public VideoDeviceDO getDevice(Long id) {
        return require(deviceMapper.selectById(requireId(id)));
    }
    /** 获取当前租户分页。 */
    @Override
    public PageResult<VideoDeviceDO> getDevicePage(VideoDevicePageReqVO req) {
        return deviceMapper.selectPage(req);
    }

    /** 通过通道查询使用的数据范围批量统计，避免在分页中逐台查询。 */
    @Override
    public java.util.Map<Long, Long> countVisibleChannels(java.util.List<Long> deviceIds) {
        return channelMapper.countByDeviceIds(deviceIds);
    }

    private Long requireId(Long id) {
        if (id == null || id <= 0) throw exception(INVALID_ARGUMENT);
        return id;
    }
    private VideoDeviceDO require(VideoDeviceDO value) {
        if (value == null || Boolean.TRUE.equals(value.getDeleted())
            || !Objects.equals(value.getTenantId(), TenantContextHolder.getRequiredTenantId())) {
            throw exception(DEVICE_NOT_EXISTS);
        }
        return value;
    }
    private void validate(VideoDeviceSaveReqVO req) {
        if (!VideoTransportEnum.contains(req.getTransport()) || !VideoStreamModeEnum.contains(req.getStreamMode())) {
            throw exception(INVALID_ARGUMENT);
        }
        try {
            if (req.getCharset() == null || !java.nio.charset.Charset.isSupported(req.getCharset())) throw exception(INVALID_ARGUMENT);
        } catch (IllegalArgumentException ex) { throw exception(INVALID_ARGUMENT); }
    }
    /**
     * 锁定设备引用的媒体节点，防止并发删除产生孤儿引用。
     *
     * <p>媒体节点是平台共享资源，不校验租户归属，只要求节点存在、未删除且已启用；
     * 节点是否在线由运行时选择策略判断，不阻止管理端保存。
     */
    private void lockParents(VideoDeviceSaveReqVO req) {
        if (req.getMediaServerId() == null) return;
        VideoMediaServerDO node = mediaServerMapper.selectForUpdate(req.getMediaServerId());
        if (node == null
                || Boolean.TRUE.equals(node.getDeleted())
                || !Boolean.TRUE.equals(node.getEnabled())) throw exception(DEVICE_INVALID_PARENT);
    }
}
