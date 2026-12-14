package com.mlr.module.iot.service.video.runtime;

import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.mysql.video.runtime.VideoOfflineEventMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 保存已核实的心跳超时，参与视频状态转换事务。 */
@Service
@RequiredArgsConstructor
public class VideoOfflineEventService {

    private final VideoOfflineEventMapper mapper;

    /** 调用方持有当前视频设备行锁，并已核验原注册代次及心跳截止时间。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void archive(VideoDeviceDO device, String registrationId, Instant happenedAt) {
        mapper.archive(device.getTenantId(), device.getId(), registrationId,
                LocalDateTime.ofInstant(happenedAt, ZoneOffset.UTC));
    }
}
