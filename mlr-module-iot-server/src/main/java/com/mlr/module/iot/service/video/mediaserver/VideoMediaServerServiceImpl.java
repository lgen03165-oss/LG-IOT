package com.mlr.module.iot.service.video.mediaserver;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerPageReqVO;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerSaveReqVO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.mediaserver.VideoMediaServerMapper;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.enums.video.VideoMediaTypeEnum;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;

import jakarta.annotation.Resource;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 媒体节点配置服务。节点为平台共享资源，查询与写入都不带租户条件；
 * 引用检查必须跨租户统计，否则会漏掉其他租户正在使用该节点的设备与录像。
 */
@Service
@Validated
public class VideoMediaServerServiceImpl implements VideoMediaServerService {

    @Resource private VideoMediaServerMapper mediaServerMapper;
    @Resource private VideoDeviceMapper deviceMapper;
    @Resource private VideoRecordMapper recordMapper;

    /** 新增媒体节点配置。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createMediaServer(VideoMediaServerSaveReqVO req) {
        if (req.getId() != null) throw exception(INVALID_ARGUMENT);
        validate(req);
        VideoMediaServerDO value = BeanUtils.toBean(req, VideoMediaServerDO.class);
        if (value.getSecret() != null && value.getSecret().isBlank()) value.setSecret(null);
        if (SecurityFrameworkUtils.getLoginUserId() == null) {
            // 从 YAML 创建节点时没有登录用户，显式使用表定义中的空审计值。
            value.setCreator("");
            value.setUpdater("");
        }
        try {
            mediaServerMapper.insert(value);
        } catch (DuplicateKeyException ex) {
            throw exception(CODE_EXISTS);
        }
        return value.getId();
    }

    /** 修改媒体节点配置。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateMediaServer(VideoMediaServerSaveReqVO req) {
        require(mediaServerMapper.selectForUpdate(requireId(req.getId())));
        validate(req);
        VideoMediaServerDO value = BeanUtils.toBean(req, VideoMediaServerDO.class);
        if (value.getSecret() != null && value.getSecret().isBlank()) value.setSecret(null);
        if (SecurityFrameworkUtils.getLoginUserId() == null) {
            // 启动时从 YAML 更新节点，更新人仍需满足数据库非空约束。
            value.setUpdater("");
        }
        try {
            mediaServerMapper.updateById(value);
        } catch (DuplicateKeyException ex) {
            throw exception(CODE_EXISTS);
        }
    }

    /** 锁定节点后跨租户检查活动引用，与子对象创建使用相同行锁。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMediaServer(Long id) {
        require(mediaServerMapper.selectForUpdate(requireId(id)));
        long referenced =
                IotTenantUtils.executeIgnoreAndUnwrap(
                        () ->
                                deviceMapper.countByMediaServerId(id)
                                        + recordMapper.countByMediaServerId(id));
        if (referenced > 0) throw exception(MEDIA_SERVER_IN_USE);
        mediaServerMapper.deleteById(id);
    }

    /** 读取活动节点详情，外部接口通过响应对象剔除密钥。 */
    @Override
    public VideoMediaServerDO getMediaServer(Long id) {
        return require(mediaServerMapper.selectById(requireId(id)));
    }

    /** 按节点编码读取活动节点。 */
    @Override
    public VideoMediaServerDO getMediaServerByNodeCode(String nodeCode) {
        if (nodeCode == null || nodeCode.isBlank()) return null;
        return mediaServerMapper.selectByNodeCode(nodeCode);
    }

    /** 分页查询节点。 */
    @Override
    public PageResult<VideoMediaServerDO> getMediaServerPage(VideoMediaServerPageReqVO req) {
        return mediaServerMapper.selectPage(req);
    }

    /** 读取全部启用节点。 */
    @Override
    public List<VideoMediaServerDO> getEnabledMediaServers() {
        return mediaServerMapper.selectEnabledList();
    }

    /** 选择可用节点：设备指定 → 默认节点 → 任一在线启用节点。 */
    @Override
    public VideoMediaServerDO chooseMediaServer(Long preferredId) {
        if (preferredId != null) {
            VideoMediaServerDO preferred = mediaServerMapper.selectById(preferredId);
            if (preferred != null
                    && !Boolean.TRUE.equals(preferred.getDeleted())
                    && Boolean.TRUE.equals(preferred.getEnabled())) return preferred;
        }
        for (VideoMediaServerDO candidate : mediaServerMapper.selectEnabledList()) {
            if (Boolean.TRUE.equals(candidate.getOnline())) return candidate;
        }
        throw exception(VIDEO_RUNTIME_UNAVAILABLE);
    }

    /** 媒体节点心跳，置为在线并记录心跳时间。 */
    @Override
    public void markOnline(Long id) {
        mediaServerMapper.update(
                null,
                new LambdaUpdateWrapper<VideoMediaServerDO>()
                        .eq(VideoMediaServerDO::getId, id)
                        .set(VideoMediaServerDO::getOnline, true)
                        .set(VideoMediaServerDO::getLastHeartbeatTime, LocalDateTime.now()));
    }

    /** 心跳超期节点置为离线，返回被置为离线的节点主键。 */
    @Override
    public List<Long> markExpiredOffline(int toleranceMultiplier, int defaultAliveIntervalSeconds) {
        List<Long> offline = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (VideoMediaServerDO node : mediaServerMapper.selectOnlineExpired(now)) {
            int interval =
                    node.getHookAliveInterval() == null || node.getHookAliveInterval() <= 0
                            ? defaultAliveIntervalSeconds
                            : node.getHookAliveInterval();
            LocalDateTime deadline =
                    now.minusSeconds((long) interval * Math.max(1, toleranceMultiplier));
            LocalDateTime heartbeat = node.getLastHeartbeatTime();
            if (heartbeat != null && heartbeat.isAfter(deadline)) continue;
            // 更新时复核本轮读到的心跳，避免把刚收到心跳的节点误判为离线。
            int changed =
                    mediaServerMapper.update(
                            null,
                            new LambdaUpdateWrapper<VideoMediaServerDO>()
                                    .eq(VideoMediaServerDO::getId, node.getId())
                                    .eq(VideoMediaServerDO::getOnline, true)
                                    .eq(heartbeat != null, VideoMediaServerDO::getLastHeartbeatTime, heartbeat)
                                    .isNull(heartbeat == null, VideoMediaServerDO::getLastHeartbeatTime)
                                    .set(VideoMediaServerDO::getOnline, false));
            if (changed > 0) offline.add(node.getId());
        }
        return offline;
    }

    private Long requireId(Long id) {
        if (id == null || id <= 0) throw exception(INVALID_ARGUMENT);
        return id;
    }

    private VideoMediaServerDO require(VideoMediaServerDO value) {
        if (value == null || Boolean.TRUE.equals(value.getDeleted())) {
            throw exception(MEDIA_SERVER_NOT_EXISTS);
        }
        return value;
    }

    private void validate(VideoMediaServerSaveReqVO req) {
        if (!VideoMediaTypeEnum.contains(req.getType())) throw exception(INVALID_ARGUMENT);
        validateRange(req.getRtpPortRange());
        validateRange(req.getSendRtpPortRange());
        if (req.getTranscodeSuffix() != null
                && !req.getTranscodeSuffix().isBlank()
                && !req.getTranscodeSuffix().matches("[A-Za-z0-9_-]{1,32}"))
            throw exception(INVALID_ARGUMENT);
    }

    private void validateRange(String range) {
        if (range == null || range.isBlank()) return;
        if (!range.matches("[0-9]{1,5}-[0-9]{1,5}")) throw exception(INVALID_ARGUMENT);
        String[] parts = range.split("-");
        int start = Integer.parseInt(parts[0]);
        int end = Integer.parseInt(parts[1]);
        if (start < 1 || end > 65535 || start > end) throw exception(INVALID_ARGUMENT);
    }
}
