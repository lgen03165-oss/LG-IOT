package com.mlr.module.iot.service.video.position;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.INVALID_ARGUMENT;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.position.vo.VideoMobilePositionPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.position.VideoMobilePositionDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.position.VideoMobilePositionMapper;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * 移动位置服务。
 *
 * <p>经纬度缺失或越界的上报不落库，避免把无效坐标画到地图上；有效坐标同时回填通道当前位置，
 * 页面不必为了看“最新位置”去扫轨迹表。
 */
@Service
@lombok.extern.slf4j.Slf4j
public class VideoMobilePositionServiceImpl implements VideoMobilePositionService {

    @Resource private VideoMobilePositionMapper positionMapper;
    @Resource private com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService platformRuntime;
    @Resource private com.mlr.module.iot.service.video.runtime.VideoEventPublisher events;
    @Resource private VideoChannelMapper channelMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long recordDevicePosition(
            Long deviceId, Long channelId, String sourceChannelCode, Map<String, String> payload) {
        return recordPosition(deviceId, channelId, sourceChannelCode, payload, "NOTIFY");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long recordQueryPosition(
            Long deviceId, Long channelId, String sourceChannelCode, Map<String, String> payload) {
        return recordPosition(deviceId, channelId, sourceChannelCode, payload, "QUERY");
    }

    private Long recordPosition(Long deviceId, Long channelId, String sourceChannelCode,
            Map<String, String> payload, String source) {
        Map<String, String> fields = payload == null ? Map.of() : payload;
        BigDecimal longitude = coordinate(fields.get("Longitude"), 180);
        BigDecimal latitude = coordinate(fields.get("Latitude"), 90);
        if (longitude == null || latitude == null) return null;
        VideoMobilePositionDO value = new VideoMobilePositionDO();
        value.setDeviceId(deviceId);
        value.setChannelId(channelId);
        value.setSourceDeviceCode(text(fields.get("DeviceID"), 20));
        value.setSourceChannelCode(text(sourceChannelCode, 20));
        value.setReportTime(time(fields.get("Time")));
        value.setLongitude(longitude);
        value.setLatitude(latitude);
        value.setAltitude(decimal(fields.get("Altitude")));
        value.setSpeed(decimal(fields.get("Speed")));
        value.setDirection(decimal(fields.get("Direction")));
        value.setSource(source);
        positionMapper.insert(value);
        // 订阅了位置的上级平台按共享关系推送；推送失败不影响本地记录。
        try {
            platformRuntime.notifyPosition(channelId, fields);
        } catch (RuntimeException ex) {
            log.warn("[recordDevicePosition][位置推送上级失败，本地记录已保留]");
        }
        events.position(value.getTenantId(), deviceId, channelId, fields);
        if (channelId != null) {
            channelMapper.update(
                    null,
                    new LambdaUpdateWrapper<VideoChannelDO>()
                            .eq(VideoChannelDO::getId, channelId)
                            .set(VideoChannelDO::getLongitude, longitude)
                            .set(VideoChannelDO::getLatitude, latitude)
                            .set(
                                    VideoChannelDO::getUpdater,
                                    String.valueOf(VideoRuntimeActor.SYSTEM_ACTOR_ID))
                            .set(VideoChannelDO::getUpdateTime, LocalDateTime.now()));
        }
        return value.getId();
    }

    @Override
    public PageResult<VideoMobilePositionDO> page(VideoMobilePositionPageReqVO req) {
        return positionMapper.selectPage(req);
    }

    @Override
    public List<VideoMobilePositionDO> track(
            Long channelId, LocalDateTime start, LocalDateTime end) {
        if (channelId == null || start == null || end == null || !end.isAfter(start))
            throw exception(INVALID_ARGUMENT);
        return positionMapper.selectTrack(channelId, start, end, 20000);
    }

    @Override
    public int cleanup(LocalDateTime deadline, int limit) {
        return positionMapper.deleteBefore(deadline, limit);
    }

    private LocalDateTime time(String value) {
        String text = text(value, 64);
        if (text == null) return LocalDateTime.now();
        try {
            return LocalDateTime.parse(text.replace(' ', 'T'));
        } catch (RuntimeException ex) {
            try {
                return LocalDateTime.ofInstant(Instant.parse(text), ZoneId.systemDefault());
            } catch (RuntimeException inner) {
                return LocalDateTime.now();
            }
        }
    }

    private String text(String value, int max) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }

    private BigDecimal decimal(String value) {
        String text = text(value, 32);
        if (text == null) return null;
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private BigDecimal coordinate(String value, int maximum) {
        BigDecimal number = decimal(value);
        if (number == null || number.abs().compareTo(BigDecimal.valueOf(maximum)) > 0) return null;
        if (number.compareTo(BigDecimal.ZERO) == 0) return null;
        return number;
    }
}
