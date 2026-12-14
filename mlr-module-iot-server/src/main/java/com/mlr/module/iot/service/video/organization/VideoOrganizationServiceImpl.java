package com.mlr.module.iot.service.video.organization;
import com.mlr.module.iot.service.video.VideoInsertGuard;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import jakarta.annotation.Resource;
import java.util.*;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;
import com.mlr.module.iot.controller.admin.video.organization.vo.*;
import com.mlr.module.iot.dal.dataobject.video.organization.VideoOrganizationDO;
import com.mlr.module.iot.dal.mysql.video.organization.VideoOrganizationMapper;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import org.springframework.dao.DuplicateKeyException;

/** 视频组织管理，修改和删除共享父行锁，避免跨租户与活动引用孤儿。 */
@Service
@Validated
public class VideoOrganizationServiceImpl implements VideoOrganizationService {
    @Resource private VideoOrganizationMapper organizationMapper;
    @Resource private VideoChannelMapper channelMapper;
    @Resource private VideoCivilCodeRegistry civilCodes;

    private void requireTenant() {
        if (TenantContextHolder.getTenantId() == null) throw exception(INVALID_ARGUMENT);
    }
    private VideoOrganizationDO lock(Long id) {
        requireTenant();
        VideoOrganizationDO row = id == null ? null : organizationMapper.selectForUpdate(id);
        if (row == null || Boolean.TRUE.equals(row.getDeleted()) || !Objects.equals(row.getTenantId(), TenantContextHolder.getRequiredTenantId())) throw exception(ORGANIZATION_NOT_EXISTS);
        return row;
    }
    private void validateParent(Long id, Long parentId, String kind) {
        Set<Long> visited = new HashSet<>();
        if (id != null) visited.add(id);
        Long current = parentId;
        while (current != null) {
            if (!visited.add(current)) throw exception(ORGANIZATION_INVALID_PARENT);
            VideoOrganizationDO parent = lock(current);
            if (!Objects.equals(kind, parent.getKind())) throw exception(ORGANIZATION_INVALID_PARENT);
            current = parent.getParentId();
        }
    }
    @Override @Transactional(rollbackFor = Exception.class)
    public Long create(VideoOrganizationSaveReqVO req) {
        requireTenant();
        organizationMapper.lockTenantTree();
        validateParent(null, req.getParentId(), req.getKind());
        VideoOrganizationDO row = BeanUtils.toBean(req, VideoOrganizationDO.class);
        row.setId(null); row.setTenantId(TenantContextHolder.getRequiredTenantId());
        try { organizationMapper.insert(row); } catch (DuplicateKeyException ex) { throw exception(CODE_EXISTS); }
        return row.getId();
    }
    @Override @Transactional(rollbackFor = Exception.class)
    public void update(VideoOrganizationSaveReqVO req) {
        requireTenant(); organizationMapper.lockTenantTree();
        VideoOrganizationDO old = lock(req.getId());
        if (!Objects.equals(old.getKind(), req.getKind()) &&
                (organizationMapper.countByParentId(old.getId()) > 0 || channelMapper.countByOrganizationId(old.getId()) > 0))
            throw exception(ORGANIZATION_IN_USE);
        validateParent(req.getId(), req.getParentId(), req.getKind());
        VideoOrganizationDO row = BeanUtils.toBean(req, VideoOrganizationDO.class);
        try { organizationMapper.updateById(row); } catch (DuplicateKeyException ex) { throw exception(CODE_EXISTS); }
        // 改了编码，挂在它下面的通道上记的还是旧编码：目录对外报的是编码，不同步就会报出一个已经不存在的组织。
        if (!Objects.equals(old.getCode(), req.getCode())) syncChannelCode(old, req.getCode());
    }

    /** 组织编码变了，把挂在它下面的通道上的对应编码一起改掉。 */
    private void syncChannelCode(VideoOrganizationDO organization, String code) {
        boolean group = "GROUP".equals(organization.getKind());
        for (var channel : channelMapper.selectByMount(organization.getKind(), organization.getId())) {
            var update = new com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO();
            update.setId(channel.getId());
            if (group) update.setBusinessGroupId(code); else update.setCivilCode(code);
            channelMapper.updateById(update);
        }
    }
    @Override @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        requireTenant(); organizationMapper.lockTenantTree();
        lock(id);
        if (organizationMapper.countByParentId(id) > 0 || channelMapper.countByOrganizationId(id) > 0)
            throw exception(ORGANIZATION_IN_USE);
        organizationMapper.deleteById(id);
    }
    @Override public VideoOrganizationDO get(Long id) {
        requireTenant();
        VideoOrganizationDO row = organizationMapper.selectById(id);
        if (row == null || Boolean.TRUE.equals(row.getDeleted()) || !Objects.equals(row.getTenantId(), TenantContextHolder.getRequiredTenantId())) throw exception(ORGANIZATION_NOT_EXISTS);
        return row;
    }
    @Override public PageResult<VideoOrganizationDO> page(VideoOrganizationPageReqVO req) {
        requireTenant(); return organizationMapper.selectPage(req);
    }
    @Override public List<VideoOrganizationDO> simpleList(String kind) {
        requireTenant();
        return organizationMapper.selectList(new com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX<VideoOrganizationDO>()
                .eq(VideoOrganizationDO::getTenantId, TenantContextHolder.getRequiredTenantId()).eqIfPresent(VideoOrganizationDO::getKind, kind).orderByAsc(VideoOrganizationDO::getSort, VideoOrganizationDO::getId));
    }

    /** 树的一层：上级为空取根层。整棵树一次性加载在通道多时会很沉，按层取。 */
    @Override public List<VideoOrganizationDO> children(String kind, Long parentId) {
        requireTenant();
        if (!"GROUP".equals(kind) && !"REGION".equals(kind)) throw exception(INVALID_ARGUMENT);
        if (parentId != null) get(parentId);
        return organizationMapper.selectChildren(kind, parentId);
    }

    /** 从根到本节点的路径；层级异常（环或跨类型）时按上级不存在处理。 */
    @Override public List<VideoOrganizationDO> path(Long id) {
        requireTenant();
        LinkedList<VideoOrganizationDO> chain = new LinkedList<>();
        Set<Long> visited = new HashSet<>();
        VideoOrganizationDO current = get(id);
        while (current != null) {
            if (!visited.add(current.getId())) throw exception(ORGANIZATION_CYCLE);
            chain.addFirst(current);
            current = current.getParentId() == null ? null : get(current.getParentId());
        }
        return chain;
    }

    /**
     * 批量挂接通道。
     *
     * <p>组织主键为空表示解除挂接。挂接前校验组织与通道都属于当前租户，
     * 避免把别的租户的通道挂到自己的组织下。
     */
    @Override @Transactional(rollbackFor = Exception.class)
    public int mountChannels(String kind, Long organizationId, List<Long> channelIds) {
        requireTenant();
        if (!"GROUP".equals(kind) && !"REGION".equals(kind)) throw exception(INVALID_ARGUMENT);
        if (channelIds == null || channelIds.isEmpty() || channelIds.size() > 500) throw exception(INVALID_ARGUMENT);
        if (organizationId != null) {
            VideoOrganizationDO organization = lock(organizationId);
            if (!kind.equals(organization.getKind())) throw exception(ORGANIZATION_INVALID_PARENT);
        }
        int changed = 0;
        for (Long channelId : channelIds) {
            var channel = channelMapper.selectForUpdate(channelId);
            if (channel == null || Boolean.TRUE.equals(channel.getDeleted())
                || !Objects.equals(channel.getTenantId(), TenantContextHolder.getRequiredTenantId()))
                throw exception(CHANNEL_NOT_EXISTS);
            channelMapper.updateOrganization(channelId, "GROUP".equals(kind), organizationId);
            changed++;
        }
        return changed;
    }

    /** 按设备批量挂接：设备下的全部通道一起处理，省得逐个勾。 */
    @Override @Transactional(rollbackFor = Exception.class)
    public int mountByDevice(String kind, Long organizationId, Long deviceId) {
        requireTenant();
        var req = new com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelPageReqVO();
        req.setDeviceId(deviceId);
        req.setPageNo(1);
        req.setPageSize(500);
        List<Long> ids = channelMapper.selectPage(req).getList().stream()
                .map(com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO::getId).toList();
        return ids.isEmpty() ? 0 : mountChannels(kind, organizationId, ids);
    }

    /**
     * 从通道上报的行政区划编码补建区划节点。
     *
     * <p>按编码长度逐级补：2 位省、4 位市、6 位区县、8 位乡镇，父子按编码前缀连起来。
     * 已存在的编码不动，只补缺的那几级。
     */
    @Override @Transactional(rollbackFor = Exception.class)
    public int syncRegionsFromChannels() {
        requireTenant();
        organizationMapper.lockTenantTree();
        Set<String> codes = new TreeSet<>();
        for (var channel : channelMapper.selectList(
                new com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX<com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO>()
                        .eq(com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO::getTenantId,
                                TenantContextHolder.getRequiredTenantId()))) {
            String code = channel.getGbCivilCode() == null || channel.getGbCivilCode().isBlank()
                    ? channel.getCivilCode() : channel.getGbCivilCode();
            if (code == null || !code.matches("[0-9]{2,8}") || code.length() % 2 != 0) continue;
            // 逐级补上级：34 → 3401 → 340102
            for (int length = 2; length <= code.length(); length += 2) codes.add(code.substring(0, length));
        }
        return upsertNodes("REGION", codes);
    }

    /** 从通道上报的业务分组编码补建分组节点。 */
    @Override @Transactional(rollbackFor = Exception.class)
    public int syncGroupsFromChannels() {
        requireTenant();
        organizationMapper.lockTenantTree();
        Set<String> codes = new TreeSet<>();
        for (var channel : channelMapper.selectList(
                new com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX<com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO>()
                        .eq(com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO::getTenantId,
                                TenantContextHolder.getRequiredTenantId()))) {
            String code = channel.getGbBusinessGroupId() == null || channel.getGbBusinessGroupId().isBlank()
                    ? channel.getBusinessGroupId() : channel.getGbBusinessGroupId();
            if (code != null && code.matches("[0-9]{20}")) codes.add(code);
        }
        return upsertNodes("GROUP", codes);
    }

    /** 按编码补建节点：已存在的跳过，新建的按编码前缀认父，区划名称查对照表。 */
    private int upsertNodes(String kind, Set<String> codes) {
        int created = 0;
        for (String code : codes) {
            if (organizationMapper.selectByCode(kind, code) != null) continue;
            VideoOrganizationDO row = new VideoOrganizationDO();
            row.setKind(kind);
            row.setCode(code);
            // 区划名称查对照表；没配表或表里没有时退回编码，至少保证节点建得出来。
            row.setName("REGION".equals(kind) ? civilCodes.name(code) : code);
            row.setSort(0);
            row.setTenantId(TenantContextHolder.getRequiredTenantId());
            if ("REGION".equals(kind) && code.length() > 2) {
                VideoOrganizationDO parent = organizationMapper.selectByCode(kind, code.substring(0, code.length() - 2));
                if (parent != null) row.setParentId(parent.getId());
            }
            // 并发下别人已补建则跳过。
            if (VideoInsertGuard.insertIgnoringDuplicate(() -> organizationMapper.insert(row))) created++;
        }
        return created;
    }
}
