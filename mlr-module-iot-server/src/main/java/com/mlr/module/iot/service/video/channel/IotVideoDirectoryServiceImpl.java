package com.mlr.module.iot.service.video.channel;

import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.common.biz.system.permission.dto.DeptDataPermissionRespDTO;
import com.mlr.framework.common.enums.UserTypeEnum;
import com.mlr.framework.common.pojo.PageParam;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.api.video.dto.IotFenceVideoSourceRespDTO;
import com.mlr.module.iot.api.video.dto.IotVideoDirectoryChannelRespDTO;
import com.mlr.module.iot.api.video.dto.IotVideoOfflineEventRespDTO;
import com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.runtime.VideoOfflineEventDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.runtime.VideoOfflineEventMapper;
import com.mlr.module.iot.service.video.runtime.FenceVideoSourceService;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

import static com.mlr.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.VIDEO_RUNTIME_UNAVAILABLE;

/** 校验当前管理账号的数据范围，提供仓储可见的通道和围栏取流凭据。 */
@Service
@Validated
public class IotVideoDirectoryServiceImpl implements IotVideoDirectoryService {

    @Resource
    private VideoChannelMapper channelMapper;
    @Resource
    private VideoOfflineEventMapper offlineEventMapper;

    @Resource
    private PermissionCommonApi permissionApi;
    @Resource
    private FenceVideoSourceService fenceVideo;
    @Value("${mlr.fence.video-base-url:}")
    private String fenceVideoBase;

    @Override
    public List<IotVideoDirectoryChannelRespDTO> list(List<Long> ids) {
        var access = requireAccess();
        return ids.isEmpty() ? List.of() : directory(channelMapper.selectByIds(ids), access);
    }

    @Override
    public List<IotVideoDirectoryChannelRespDTO> visible() {
        var access = requireAccess();
        var request = new VideoChannelPageReqVO();
        request.setDirectory(false);
        request.setPageSize(PageParam.PAGE_SIZE_NONE);
        // 与实时监控使用同一目录查询和部门数据权限，只回传候选所需字段。
        return directory(channelMapper.selectPage(request).getList(), access);
    }

    @Override
    public List<IotVideoOfflineEventRespDTO> offlineEvents(Long channelId) {
        VideoChannelDO channel = requireOfflineChannel(channelId);
        return offlineEventMapper.selectRecent(channel.getTenantId(), channelId, channel.getDeviceId()).stream()
                .map(IotVideoDirectoryServiceImpl::offlineEventResponse).toList();
    }

    @Override
    public IotVideoOfflineEventRespDTO offlineEvent(Long channelId, Long eventId) {
        VideoChannelDO channel = requireOfflineChannel(channelId);
        VideoOfflineEventDO row = offlineEventMapper.selectOriginal(channel.getTenantId(), channelId,
                channel.getDeviceId(), eventId);
        return row == null ? null : offlineEventResponse(row);
    }

    private VideoChannelDO requireOfflineChannel(Long channelId) {
        var access = requireAccess();
        VideoChannelDO channel = channelMapper.selectById(channelId);
        if (channel == null || !visible(channel, access) || channel.isAudioOutput()) {
            throw exception(FORBIDDEN);
        }
        return channel;
    }

    private static IotVideoOfflineEventRespDTO offlineEventResponse(VideoOfflineEventDO row) {
        return new IotVideoOfflineEventRespDTO(row.getId(), row.getChannelId(), row.getDeviceName(),
                row.getDeviceCode(), row.getHappenedTime().toInstant(ZoneOffset.UTC));
    }

    @Override
    public IotFenceVideoSourceRespDTO fenceSource(Long id) {
        var access = requireAccess();
        var channel = channelMapper.selectById(id);
        if (channel == null || !visible(channel, access) || channel.isAudioOutput()) {
            throw exception(FORBIDDEN);
        }
        if (fenceVideoBase.isBlank()) {
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        }
        // 按当前通道归属签发给分析服务，地址不会经过后台业务响应返回客户端。
        String url = fenceVideoBase.replaceFirst("/$", "") + "/internal/warehouse-fence-stream/"
                + fenceVideo.warehouseSourceToken(channel);
        return new IotFenceVideoSourceRespDTO(url, fenceVideo.revision(channel), channel.getDeptId());
    }

    private DirectoryAccess requireAccess() {
        LoginUser user = SecurityFrameworkUtils.getLoginUser();
        if (user == null || !UserTypeEnum.ADMIN.getValue().equals(user.getUserType())
                || SecurityFrameworkUtils.skipPermissionCheck()) {
            throw exception(FORBIDDEN);
        }
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        if (!tenantId.equals(user.getTenantId())) {
            throw exception(FORBIDDEN);
        }
        DeptDataPermissionRespDTO scope = permissionApi.getDeptDataPermission(user.getId()).getCheckedData();
        if (scope == null || scope.getEnterpriseId() == null || scope.getDeptId() == null
                || scope.getEnterpriseDeptIds() == null
                || !scope.getEnterpriseDeptIds().contains(scope.getEnterpriseId())
                || !scope.getEnterpriseDeptIds().contains(scope.getDeptId())) {
            throw exception(FORBIDDEN);
        }
        return new DirectoryAccess(tenantId, user.getId(), scope);
    }

    private List<IotVideoDirectoryChannelRespDTO> directory(List<VideoChannelDO> channels, DirectoryAccess access) {
        return channels.stream().filter(channel -> visible(channel, access) && !channel.isAudioOutput())
                .map(channel -> new IotVideoDirectoryChannelRespDTO(
                        channel.getId(), channel.getName(), channel.getDeptId())).toList();
    }

    private boolean visible(VideoChannelDO channel, DirectoryAccess access) {
        // 目录容器无实况能力，仓储只能绑定真实可预览的叶子通道。
        return access.tenantId().equals(channel.getTenantId()) && canRead(channel, access.scope(), access.userId())
                && !Boolean.TRUE.equals(channel.getParental())
                && (channel.getChannelType() == null || "CHANNEL".equals(channel.getChannelType()))
                && (channel.getSubCount() == null || channel.getSubCount() <= 0);
    }

    private boolean canRead(VideoChannelDO channel, DeptDataPermissionRespDTO scope, Long userId) {
        Long deptId = channel.getDeptId();
        // 全量岗位权限仍受企业边界约束，未归属通道不参与仓储绑定。
        if (deptId == null || !scope.getEnterpriseDeptIds().contains(deptId)) {
            return false;
        }
        return Boolean.TRUE.equals(scope.getAll())
                || (scope.getDeptIds() != null && scope.getDeptIds().contains(deptId))
                || (Boolean.TRUE.equals(scope.getSelf()) && Objects.equals(channel.getCreator(), userId.toString()));
    }

    private record DirectoryAccess(Long tenantId, Long userId, DeptDataPermissionRespDTO scope) {
    }
}
