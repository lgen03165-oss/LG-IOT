package com.mlr.module.iot.service.video.evidence;

import cn.hutool.core.util.StrUtil;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.api.video.evidence.dto.VideoEvidenceProbeReqDTO;
import com.mlr.module.iot.api.video.evidence.dto.VideoEvidenceProbeRespDTO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 影像证据探查：按「国标设备号 + 通道号 + 时间段」查视频平台里这路摄像头的事实
 *
 * <p>只读已有的设备、通道与平台录像索引（iot_video_record），不建视频会话、不发设备指令，
 * 因而与视频会话、租约那一套互不影响。录像有无只认平台已存的片段，不猜测设备本地卡录。
 */
@Service
@RequiredArgsConstructor
public class VideoEvidenceProbeService {

    private final VideoDeviceMapper deviceMapper;
    private final VideoChannelMapper channelMapper;
    private final VideoRecordMapper recordMapper;

    public List<VideoEvidenceProbeRespDTO> probe(VideoEvidenceProbeReqDTO req) {
        List<VideoEvidenceProbeRespDTO> result = new ArrayList<>();
        if (req == null || req.getItems() == null) {
            return result;
        }
        for (VideoEvidenceProbeReqDTO.Item item : req.getItems()) {
            result.add(probeOne(item));
        }
        return result;
    }

    private VideoEvidenceProbeRespDTO probeOne(VideoEvidenceProbeReqDTO.Item item) {
        VideoEvidenceProbeRespDTO resp = new VideoEvidenceProbeRespDTO();
        resp.setChannelFound(false);
        if (item == null) {
            return resp;
        }
        resp.setDeviceCode(item.getDeviceCode());
        resp.setChannelCode(item.getChannelCode());
        if (StrUtil.hasBlank(item.getDeviceCode(), item.getChannelCode())) {
            return resp;
        }
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        VideoDeviceDO device = deviceMapper.selectOne(new LambdaQueryWrapperX<VideoDeviceDO>()
                .eq(VideoDeviceDO::getTenantId, tenantId)
                .eq(VideoDeviceDO::getGbDeviceId, item.getDeviceCode().trim())
                .last("LIMIT 1"));
        if (device == null || Boolean.TRUE.equals(device.getDeleted()) || !Objects.equals(device.getTenantId(), tenantId)) {
            return resp;
        }
        VideoChannelDO channel = matchChannel(channelMapper.selectList(new LambdaQueryWrapperX<VideoChannelDO>()
                .eq(VideoChannelDO::getTenantId, tenantId)
                .eq(VideoChannelDO::getDeviceId, device.getId())), item.getChannelCode().trim());
        if (channel == null || Boolean.TRUE.equals(channel.getDeleted()) || !Objects.equals(channel.getTenantId(), tenantId)) {
            return resp;
        }
        resp.setChannelFound(true);
        resp.setChannelId(channel.getId());
        resp.setChannelName(StrUtil.blankToDefault(channel.getCustomName(), channel.getName()));
        resp.setDeviceOnline(Boolean.TRUE.equals(device.getOnline()));
        resp.setChannelOnline(Boolean.TRUE.equals(channel.getOnline()));
        if (item.getStartTime() != null && item.getEndTime() != null
                && !item.getEndTime().isBefore(item.getStartTime())) {
            for (VideoRecordDO record : recordMapper.selectByRange(channel.getId(), item.getStartTime(), item.getEndTime())) {
                // 仅完成且非空的当前租户/通道索引；不以元数据代替磁盘存在或文件授权验收。
                if (record.getId() == null || Boolean.TRUE.equals(record.getDeleted())
                        // 历史下载切片是本次录制时钟，未经历史时间映射核验不能充当事件时窗覆盖。
                        || record.getExtra() != null && record.getExtra().containsKey("_record_task_id")
                        || !Objects.equals(record.getTenantId(), tenantId) || !Objects.equals(record.getChannelId(), channel.getId())
                        || record.getStartTime() == null || record.getEndTime() == null
                        || !record.getEndTime().isAfter(record.getStartTime())
                        || record.getMediaServerId() == null || StrUtil.isBlank(record.getFilePath())
                        || record.getFileSize() == null || record.getFileSize() <= 0
                        || record.getDurationMs() == null || record.getDurationMs() <= 0) {
                    continue;
                }
                VideoEvidenceProbeRespDTO.Segment segment = new VideoEvidenceProbeRespDTO.Segment();
                segment.setRecordId(record.getId());
                segment.setStartTime(record.getStartTime());
                segment.setEndTime(record.getEndTime());
                resp.getSegments().add(segment);
            }
        }
        return resp;
    }

    /** 通道号优先对设备上报的原始编码，其次对国标编码；对不上返回 null，不拿第一路凑数 */
    static VideoChannelDO matchChannel(List<VideoChannelDO> channels, String channelCode) {
        if (channels == null) {
            return null;
        }
        for (VideoChannelDO channel : channels) {
            if (Objects.equals(channelCode, channel.getSourceChannelId())) {
                return channel;
            }
        }
        for (VideoChannelDO channel : channels) {
            if (Objects.equals(channelCode, channel.getGbChannelId())) {
                return channel;
            }
        }
        return null;
    }

}
