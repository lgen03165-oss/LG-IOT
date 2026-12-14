package com.mlr.module.iot.service.video.channel;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.enums.video.*;
import com.mlr.module.iot.enums.video.VideoGbCodeConstants;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DuplicateKeyException;
import java.util.Objects;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;
import com.mlr.module.iot.controller.admin.video.channel.vo.*;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.mysql.video.organization.VideoOrganizationMapper;
import com.mlr.module.iot.dal.dataobject.video.organization.VideoOrganizationDO;
import com.mlr.module.iot.dal.mysql.video.recordplan.VideoRecordPlanMapper;
import com.mlr.module.iot.dal.dataobject.video.recordplan.VideoRecordPlanDO;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
/** 视频通道配置服务，事务内校验归属、活动引用及唯一约束。 */
@Service
@Validated
public class VideoChannelServiceImpl implements VideoChannelService {
    @Resource private VideoChannelMapper channelMapper;
    @Resource private VideoDeviceMapper deviceMapper;
    @Resource private VideoOrganizationMapper organizationMapper;
    @Resource private VideoRecordPlanMapper recordPlanMapper;
    @Resource private VideoRecordMapper recordMapper;
    @Resource private com.mlr.module.iot.dal.mysql.video.source.VideoStreamPushMapper streamPushMapper;
    @Resource private com.mlr.module.iot.dal.mysql.video.source.VideoStreamProxyMapper streamProxyMapper;
    /** 新增视频通道配置。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createChannel(VideoChannelSaveReqVO req) {
        if (req.getId() != null) throw exception(INVALID_ARGUMENT);
        validate(req);
        lockParents(req);
        VideoChannelDO value = BeanUtils.toBean(req, VideoChannelDO.class);
        value.setTenantId(TenantContextHolder.getRequiredTenantId());
        // 后台建档沿用已认证账号的所属部门。协议自动建档可单独确定归属。
        value.setDeptId(com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserDeptId());
        try { channelMapper.insert(value); }
        catch (DuplicateKeyException ex) { throw exception(CODE_EXISTS); }
        return value.getId();
    }
    /** 修改视频通道配置。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateChannel(VideoChannelSaveReqVO req) {
        Long id = requireId(req.getId());
        validate(req);
        // 与设备归属变更、目录落库保持相同顺序，先锁父设备再锁通道。
        lockParents(req);
        require(channelMapper.selectForUpdate(id));
        VideoChannelDO value = BeanUtils.toBean(req, VideoChannelDO.class);
        value.setTenantId(TenantContextHolder.getRequiredTenantId());
        try { channelMapper.updateById(value); }
        catch (DuplicateKeyException ex) { throw exception(CODE_EXISTS); }
    }
    /** 先锁设备再锁通道，唯一索引负责拦截并发目录上报产生的编码冲突。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void bindGb(VideoChannelGbBindingReqVO req) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        VideoDeviceDO found = deviceMapper.selectOne(
                new com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX<VideoDeviceDO>()
                        .eq(VideoDeviceDO::getTenantId, tenantId)
                        .eq(VideoDeviceDO::getGbDeviceId, req.getDeviceCode()));
        if (found == null) throw exception(INVALID_ARGUMENT);
        VideoDeviceDO device = deviceMapper.selectForUpdate(found.getId());
        if (device == null || !Objects.equals(device.getGbDeviceId(), req.getDeviceCode())) {
            throw exception(INVALID_ARGUMENT);
        }
        VideoChannelDO channel = require(channelMapper.selectForUpdate(req.getId()));
        if (!"GB28181".equals(channel.getSourceType())) throw exception(INVALID_ARGUMENT);
        if (Objects.equals(channel.getDeviceId(), device.getId())
                && Objects.equals(channel.getSourceChannelId(), req.getChannelCode())
                && Objects.equals(channel.getGbChannelId(), req.getChannelCode())) {
            return;
        }
        try {
            channelMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<VideoChannelDO>()
                    .eq(VideoChannelDO::getTenantId, tenantId)
                    .eq(VideoChannelDO::getId, channel.getId())
                    .set(VideoChannelDO::getDeviceId, device.getId())
                    .set(VideoChannelDO::getSourceChannelId, req.getChannelCode())
                    .set(VideoChannelDO::getGbChannelId, req.getChannelCode())
                    .set(VideoChannelDO::getParentChannelCode, null));
        } catch (DuplicateKeyException ex) {
            throw exception(CODE_EXISTS);
        }
    }

    /** 锁定父对象后检查活动引用，与子对象创建使用相同行锁。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteChannel(Long id) {
        require(channelMapper.selectForUpdate(requireId(id)));
        if (recordMapper.countByChannelId(id) > 0) throw exception(CHANNEL_IN_USE);
        channelMapper.deleteById(id);
    }
    /** 获取当前租户详情，外部接口通过响应对象剔除密钥。 */
    @Override
    public VideoChannelDO getChannel(Long id) {
        return require(channelMapper.selectById(requireId(id)));
    }
    /** 获取当前租户分页。 */
    @Override
    public PageResult<VideoChannelDO> getChannelPage(VideoChannelPageReqVO req) {
        if (org.springframework.util.StringUtils.hasText(req.getParentCode()) && req.getDeviceId() == null)
            throw exception(INVALID_ARGUMENT);
        return channelMapper.selectPage(req);
    }
    /** 子目录通道：目录树按国标编码组织，这里按上级编码取下一层。 */
    @Override
    public java.util.List<VideoChannelDO> getChildren(String parentCode) {
        if (parentCode == null || !parentCode.matches("[0-9]{2,20}")) throw exception(INVALID_ARGUMENT);
        return channelMapper.selectByParentCode(parentCode);
    }

    /**
     * 批量设置码流类型。
     *
     * <p>传空值表示重置为设备默认：清掉平台这一层的指定，取流时不再附加码流参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateStreamIdentification(java.util.List<Long> ids, String streamIdentification) {
        if (ids == null || ids.isEmpty() || ids.size() > 500) throw exception(INVALID_ARGUMENT);
        if (!com.mlr.module.iot.core.video.VideoStreamIdentification.isConfigurationValid(streamIdentification))
            throw exception(INVALID_ARGUMENT);
        for (Long id : ids) {
            require(channelMapper.selectForUpdate(requireId(id)));
            // 部分更新需要显式指定列，避免把目录字段写成空值。
            channelMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<VideoChannelDO>()
                    .eq(VideoChannelDO::getId, id)
                    .set(VideoChannelDO::getStreamIdentification,
                            streamIdentification == null || streamIdentification.isBlank() ? null : streamIdentification));
        }
    }

    /** 只更新当前设备与数据范围中匹配的通道，分批提交到同一事务。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateDeviceStreamIdentification(Long deviceId, String streamIdentification) {
        requireId(deviceId);
        VideoDeviceDO device = deviceMapper.selectForUpdate(deviceId);
        if (device == null || Boolean.TRUE.equals(device.getDeleted())
                || !Objects.equals(device.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(CHANNEL_INVALID_PARENT);
        if (!com.mlr.module.iot.core.video.VideoStreamIdentification.isConfigurationValid(streamIdentification))
            throw exception(INVALID_ARGUMENT);
        var ids = channelMapper.selectIdsByDeviceIds(java.util.List.of(deviceId));
        String value = org.springframework.util.StringUtils.hasText(streamIdentification) ? streamIdentification : null;
        int changed = 0;
        for (int offset = 0; offset < ids.size(); offset += 500) {
            changed += channelMapper.update(null,
                    new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<VideoChannelDO>()
                            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
                            .eq(VideoChannelDO::getDeviceId, deviceId)
                            .in(VideoChannelDO::getId, ids.subList(offset, Math.min(ids.size(), offset + 500)))
                            .set(VideoChannelDO::getStreamIdentification, value));
        }
        return changed;
    }

    /** 单独更新平台的通道音频开关，保留设备目录其余字段。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateAudio(Long id, boolean enabled) {
        require(channelMapper.selectForUpdate(requireId(id)));
        channelMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<VideoChannelDO>()
                .eq(VideoChannelDO::getId, id)
                .set(VideoChannelDO::getHasAudio, enabled));
    }

    /**
     * 编辑对外覆盖值。
     *
     * <p>只写 gb_* 覆盖层；设备上报的原始字段一个不动，重置时还能退回去。
     * 对外编码要全局活动唯一，冲突时按编码已存在处理。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateOverride(VideoChannelOverrideReqVO req) {
        require(channelMapper.selectForUpdate(requireId(req.getId())));
        // 目录字段使用 ALWAYS 更新策略，覆盖层只写本次提交的字段。
        var update = new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<VideoChannelDO>()
                .eq(VideoChannelDO::getId, req.getId());
        if (req.getGbChannelId() != null) update.set(VideoChannelDO::getGbChannelId, req.getGbChannelId());
        if (req.getGbName() != null) update.set(VideoChannelDO::getGbName, req.getGbName());
        if (req.getGbManufacturer() != null) update.set(VideoChannelDO::getGbManufacturer, req.getGbManufacturer());
        if (req.getGbModel() != null) update.set(VideoChannelDO::getGbModel, req.getGbModel());
        if (req.getGbOwner() != null) update.set(VideoChannelDO::getGbOwner, req.getGbOwner());
        if (req.getGbCivilCode() != null) update.set(VideoChannelDO::getGbCivilCode, req.getGbCivilCode());
        if (req.getGbBlock() != null) update.set(VideoChannelDO::getGbBlock, req.getGbBlock());
        if (req.getGbAddress() != null) update.set(VideoChannelDO::getGbAddress, req.getGbAddress());
        if (req.getGbParentId() != null) update.set(VideoChannelDO::getGbParentId, req.getGbParentId());
        if (req.getGbBusinessGroupId() != null) update.set(VideoChannelDO::getGbBusinessGroupId, req.getGbBusinessGroupId());
        if (req.getGbPtzType() != null) update.set(VideoChannelDO::getGbPtzType, req.getGbPtzType());
        if (req.getGbLongitude() != null) update.set(VideoChannelDO::getGbLongitude, req.getGbLongitude());
        if (req.getGbLatitude() != null) update.set(VideoChannelDO::getGbLatitude, req.getGbLatitude());
        if (req.getGbRegisterWay() != null) update.set(VideoChannelDO::getGbRegisterWay, req.getGbRegisterWay());
        if (req.getGbSecrecy() != null) update.set(VideoChannelDO::getGbSecrecy, req.getGbSecrecy());
        if (update.getSqlSet() == null || update.getSqlSet().isBlank()) return;
        try { channelMapper.update(null, update); }
        catch (DuplicateKeyException ex) { throw exception(CODE_EXISTS); }
    }

    /** 重置对外覆盖值：清空 gb_* 这一层，平台对外公布的就回到设备上报值。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void resetOverride(Long id, java.util.Set<String> fields) {
        var allowed = java.util.Set.of("gbChannelId", "gbName", "gbManufacturer", "gbModel", "gbOwner", "gbCivilCode", "gbBlock", "gbAddress", "gbParentId", "gbBusinessGroupId", "gbPtzType", "gbLongitude", "gbLatitude", "gbRegisterWay", "gbSecrecy");
        var selected = fields == null ? allowed : fields;
        if (selected.isEmpty() || !allowed.containsAll(selected)) throw exception(INVALID_ARGUMENT);
        VideoChannelDO current = require(channelMapper.selectForUpdate(requireId(id)));
        // 只清选中的覆盖字段，恢复编码时保留原始国标编号。
        var update = new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<VideoChannelDO>()
                .eq(VideoChannelDO::getId, id)
                .set(selected.contains("gbChannelId"), VideoChannelDO::getGbChannelId, current.getSourceChannelId())
                .set(selected.contains("gbName"), VideoChannelDO::getGbName, null)
                .set(selected.contains("gbManufacturer"), VideoChannelDO::getGbManufacturer, null)
                .set(selected.contains("gbModel"), VideoChannelDO::getGbModel, null)
                .set(selected.contains("gbOwner"), VideoChannelDO::getGbOwner, null)
                .set(selected.contains("gbCivilCode"), VideoChannelDO::getGbCivilCode, null)
                .set(selected.contains("gbBlock"), VideoChannelDO::getGbBlock, null)
                .set(selected.contains("gbAddress"), VideoChannelDO::getGbAddress, null)
                .set(selected.contains("gbParentId"), VideoChannelDO::getGbParentId, null)
                .set(selected.contains("gbBusinessGroupId"), VideoChannelDO::getGbBusinessGroupId, null)
                .set(selected.contains("gbPtzType"), VideoChannelDO::getGbPtzType, null)
                .set(selected.contains("gbLongitude"), VideoChannelDO::getGbLongitude, null)
                .set(selected.contains("gbLatitude"), VideoChannelDO::getGbLatitude, null)
                .set(selected.contains("gbRegisterWay"), VideoChannelDO::getGbRegisterWay, null)
                .set(selected.contains("gbSecrecy"), VideoChannelDO::getGbSecrecy, null);
        try { channelMapper.update(null, update); }
        catch (DuplicateKeyException ex) { throw exception(CODE_EXISTS); }
    }

    /** 挂接指向的组织已经不在：这类通道在组织树里看不见，得单独列出来处理。 */
    @Override
    public java.util.List<VideoChannelDO> getBrokenMounts(String kind) {
        String value = kindOf(kind);
        java.util.List<VideoChannelDO> broken = new java.util.ArrayList<>();
        for (VideoChannelDO channel : channelMapper.selectMounted(value)) {
            Long organizationId = "GROUP".equals(value) ? channel.getGroupId() : channel.getRegionId();
            VideoOrganizationDO organization = organizationMapper.selectById(organizationId);
            if (organization == null || Boolean.TRUE.equals(organization.getDeleted())
                || !Objects.equals(organization.getTenantId(), channel.getTenantId())
                || !value.equals(organization.getKind())) broken.add(channel);
        }
        return broken;
    }

    /** 清理挂接异常：把指向已不存在组织的挂接置空，通道本身保留。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int cleanBrokenMounts(String kind) {
        String value = kindOf(kind);
        java.util.List<VideoChannelDO> broken = getBrokenMounts(value);
        for (VideoChannelDO channel : broken) {
            require(channelMapper.selectForUpdate(channel.getId()));
            VideoChannelDO update = new VideoChannelDO();
            update.setId(channel.getId());
            if ("GROUP".equals(value)) update.setGroupId(null); else update.setRegionId(null);
            channelMapper.updateById(update);
        }
        return broken.size();
    }

    /** 设备与通道数量概览，供首页与运维页展示。 */
    @Override
    public java.util.Map<String, Long> statistics() {
        java.util.Map<String, Long> values = new java.util.LinkedHashMap<>();
        values.put("channelTotal", channelMapper.countByOnline(null));
        values.put("channelOnline", channelMapper.countByOnline(true));
        values.put("deviceTotal", deviceMapper.countByOnline(null));
        values.put("deviceOnline", deviceMapper.countByOnline(true));
        // 推流与拉流代理也是通道的来源，概览里少了这两类就看不全平台在接多少路流。
        values.put("pushTotal", streamPushMapper.countByPushing(null));
        values.put("pushOnline", streamPushMapper.countByPushing(true));
        values.put("proxyTotal", streamProxyMapper.countByPulling(null));
        values.put("proxyOnline", streamProxyMapper.countByPulling(true));
        return values;
    }

    /**
     * 生成下一个可用的 20 位国标编码。
     *
     * <p>结构是中心编码 8 位 + 行业 2 位 + 类型 3 位 + 网络标识 1 位 + 序号 6 位；
     * 序号在同前缀内取当前最大值加一，只保证生成时不撞，落库仍由唯一约束兜底。
     */
    @Override
    public String nextGbCode(String centerCode, String industry, String deviceType, String network) {
        if (centerCode == null || !centerCode.matches("[0-9]{8}")
            || industry == null || !VideoGbCodeConstants.INDUSTRY.containsKey(industry)
            || deviceType == null || !VideoGbCodeConstants.DEVICE_TYPE.containsKey(deviceType)
            || network == null || !VideoGbCodeConstants.NETWORK.containsKey(network))
            throw exception(INVALID_ARGUMENT);
        String prefix = centerCode + industry + deviceType + network;
        long max = 0;
        for (VideoChannelDO channel : channelMapper.selectByCodePrefix(prefix)) {
            String code = channel.getSourceChannelId();
            if (code == null || code.length() != 20 || !code.startsWith(prefix)) continue;
            try { max = Math.max(max, Long.parseLong(code.substring(14))); }
            catch (NumberFormatException ignored) { /* 非数字后缀不参与取号 */ }
        }
        if (max >= 999999) throw exception(CODE_EXISTS);
        return prefix + String.format("%06d", max + 1);
    }

    private String kindOf(String kind) {
        if (!"GROUP".equals(kind) && !"REGION".equals(kind)) throw exception(INVALID_ARGUMENT);
        return kind;
    }

    private Long requireId(Long id) {
        if (id == null || id <= 0) throw exception(INVALID_ARGUMENT);
        return id;
    }
    private VideoChannelDO require(VideoChannelDO value) {
        if (value == null || Boolean.TRUE.equals(value.getDeleted())
            || !Objects.equals(value.getTenantId(), TenantContextHolder.getRequiredTenantId())) {
            throw exception(CHANNEL_NOT_EXISTS);
        }
        return value;
    }
    /**
     * 按来源类型校验归属。
     *
     * <p>国标通道挂在设备下，推流与拉流代理通道挂在来源记录下；两者必须二选一，
     * 否则同一条通道会有两个说法不同的来源，播放与级联都无从判断。
     */
    private void validate(VideoChannelSaveReqVO req) {
        String source = req.getSourceType() == null ? "GB28181" : req.getSourceType();
        if ("GB28181".equals(source)) {
            if (req.getDeviceId() == null || req.getSourceId() != null)
                throw exception(CHANNEL_INVALID_PARENT);
            return;
        }
        if (req.getDeviceId() != null || req.getSourceId() == null)
            throw exception(CHANNEL_INVALID_PARENT);
        boolean exists =
                "PUSH".equals(source)
                        ? owned(streamPushMapper.selectById(req.getSourceId()))
                        : owned(streamProxyMapper.selectById(req.getSourceId()));
        if (!exists) throw exception(CHANNEL_INVALID_PARENT);
    }

    /** 来源记录必须存在、未删除且属于当前租户。 */
    private boolean owned(com.mlr.framework.tenant.core.db.TenantBaseDO value) {
        return value != null
                && !Boolean.TRUE.equals(value.getDeleted())
                && Objects.equals(value.getTenantId(), TenantContextHolder.getRequiredTenantId());
    }
    private void lockParents(VideoChannelSaveReqVO req) {
        if (req.getDeviceId() != null) {
            VideoDeviceDO device = deviceMapper.selectForUpdate(req.getDeviceId());
            if (device == null || Boolean.TRUE.equals(device.getDeleted())
                || !Objects.equals(device.getTenantId(), TenantContextHolder.getRequiredTenantId())) throw exception(CHANNEL_INVALID_PARENT);
        }
        // 相同组织表按主键顺序加锁，减少多关联并发调整的反向等待。
        java.util.SortedMap<Long, String> organizations = new java.util.TreeMap<>();
        if (req.getGroupId() != null) organizations.put(req.getGroupId(), VideoOrganizationKindEnum.GROUP.getValue());
        if (req.getRegionId() != null) {
            if (Objects.equals(req.getGroupId(), req.getRegionId())) throw exception(CHANNEL_INVALID_PARENT);
            organizations.put(req.getRegionId(), VideoOrganizationKindEnum.REGION.getValue());
        }
        organizations.forEach((id, kind) -> {
            VideoOrganizationDO organization = organizationMapper.selectForUpdate(id);
            if (organization == null || Boolean.TRUE.equals(organization.getDeleted())
                || !Objects.equals(organization.getTenantId(), TenantContextHolder.getRequiredTenantId())
                || !kind.equals(organization.getKind())) throw exception(CHANNEL_INVALID_PARENT);
        });
        if (req.getRecordPlanId() != null) {
            VideoRecordPlanDO plan = recordPlanMapper.selectForUpdate(req.getRecordPlanId());
            if (plan == null || Boolean.TRUE.equals(plan.getDeleted())
                || !Objects.equals(plan.getTenantId(), TenantContextHolder.getRequiredTenantId())) throw exception(CHANNEL_INVALID_PARENT);
        }
    }
}
