package com.mlr.module.iot.service.video.snapshot;

import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;

import lombok.extern.slf4j.Slf4j;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;

/**
 * 通道封面维护。
 *
 * <p>只给**正在播**的通道截封面：截图要从媒体节点取，不在播就没有流可截，
 * 为了一张缩略图去拉流会占用设备的并发路数，不值得。
 *
 * <p>同一通道两次封面之间有最短间隔，避免长时间预览时反复截图打满媒体节点。
 */
@Service
@Validated
@Slf4j
public class VideoSnapshotMaintenanceServiceImpl implements VideoSnapshotMaintenanceService {

    @Resource
    private VideoRuntimeProperties properties;
    @Resource
    private VideoRuntimeStore store;
    @Resource
    private VideoChannelMapper channelMapper;
    @Resource
    private VideoSnapshotService snapshots;

    @Override
    public void refreshSnapshots() {
        if (!properties.isEnabled()) {
            return;
        }
        snapshots.expirePendingAlarms(128);
        if (!properties.isSnapshotEnabled()) {
            return;
        }
        LocalDateTime earliest = LocalDateTime.now().minusSeconds(properties.getSnapshotIntervalSeconds());
        for (VideoOperation operation : store.operations()) {
            if (operation.getState() != VideoOperation.State.READY
                    || operation.getKind() != VideoOperation.Kind.PREVIEW
                    || operation.getChannelId() == null
                    || operation.getTenantId() == null) continue;
            try {
                VideoRuntimeActor.run(
                        operation.getTenantId(),
                        () -> {
                            VideoChannelDO channel = channelMapper.selectById(operation.getChannelId());
                            if (channel == null
                                    || (channel.getSnapshotTime() != null
                                            && channel.getSnapshotTime().isAfter(earliest))) return null;
                            snapshots.captureChannel(channel.getId());
                            return null;
                        });
            } catch (RuntimeException ex) {
                log.debug("[execute][通道{}封面截取失败，下轮再试]", operation.getChannelId());
            }
        }
    }
}
