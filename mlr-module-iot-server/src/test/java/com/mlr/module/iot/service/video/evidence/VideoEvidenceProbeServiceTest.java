package com.mlr.module.iot.service.video.evidence;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.api.video.evidence.dto.VideoEvidenceProbeReqDTO;
import com.mlr.module.iot.api.video.evidence.dto.VideoEvidenceProbeRespDTO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 影像证据探查：找不到就如实说找不到，没写完的录像片段不算录下来了
 */
class VideoEvidenceProbeServiceTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 10, 2, 9, 0, 0);

    private final VideoDeviceMapper deviceMapper = mock(VideoDeviceMapper.class);
    private final VideoChannelMapper channelMapper = mock(VideoChannelMapper.class);
    private final VideoRecordMapper recordMapper = mock(VideoRecordMapper.class);
    private final VideoEvidenceProbeService service =
            new VideoEvidenceProbeService(deviceMapper, channelMapper, recordMapper);

    @BeforeEach
    void setUp() {
        TenantContextHolder.setTenantId(1L);
        // 查询条件用 Lambda 取列名，需先登记实体元数据
        var builder = new org.apache.ibatis.builder.MapperBuilderAssistant(
                new com.baomidou.mybatisplus.core.MybatisConfiguration(), "video-evidence-test");
        builder.setCurrentNamespace("video.evidence.test");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(builder, VideoChannelDO.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(builder, VideoDeviceDO.class);
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    void 通道号优先对设备原始编码_其次国标编码_对不上不凑数() {
        VideoChannelDO a = channel(1L, "SRC-1", "GB-1");
        VideoChannelDO b = channel(2L, "SRC-2", "GB-2");
        assertSame(b, VideoEvidenceProbeService.matchChannel(List.of(a, b), "SRC-2"));
        assertSame(a, VideoEvidenceProbeService.matchChannel(List.of(a, b), "GB-1"));
        assertNull(VideoEvidenceProbeService.matchChannel(List.of(a, b), "GB-3"));
    }

    @Test
    void 设备找不到_channelFound为false() {
        when(deviceMapper.selectOne(any())).thenReturn(null);
        VideoEvidenceProbeRespDTO r = service.probe(req("D1", "C1")).get(0);
        assertFalse(r.getChannelFound());
        assertNull(r.getChannelId());
    }

    @Test
    void 找到通道_回在线状态与片段_未写完的片段剔除() {
        VideoDeviceDO device = new VideoDeviceDO();
        device.setId(10L);
        device.setTenantId(1L);
        device.setOnline(true);
        when(deviceMapper.selectOne(any())).thenReturn(device);
        VideoChannelDO ch = channel(7L, "C1", "GB-C1");
        ch.setOnline(false);
        when(channelMapper.selectList(any())).thenReturn(List.of(ch));
        VideoRecordDO done = new VideoRecordDO();
        done.setId(1L);
        done.setTenantId(1L); done.setChannelId(7L); done.setMediaServerId(3L);
        done.setFilePath("/opt/media/www/record/done.mp4"); done.setFileSize(1024L); done.setDurationMs(120_000L);
        done.setStartTime(T.minusMinutes(1));
        done.setEndTime(T.plusMinutes(1));
        VideoRecordDO writing = new VideoRecordDO();
        writing.setId(2L);
        writing.setStartTime(T);
        VideoRecordDO empty = new VideoRecordDO();
        org.springframework.beans.BeanUtils.copyProperties(done, empty); empty.setId(3L); empty.setFileSize(0L);
        VideoRecordDO foreign = new VideoRecordDO();
        org.springframework.beans.BeanUtils.copyProperties(done, foreign); foreign.setId(4L); foreign.setTenantId(2L);
        VideoRecordDO downloaded = new VideoRecordDO();
        org.springframework.beans.BeanUtils.copyProperties(done, downloaded);
        downloaded.setId(5L);
        downloaded.setExtra(java.util.Map.of("_record_task_id", 100L));
        when(recordMapper.selectByRange(eq(7L), any(), any()))
                .thenReturn(List.of(done, writing, empty, foreign, downloaded));

        VideoEvidenceProbeRespDTO r = service.probe(req("D1", "C1")).get(0);

        assertTrue(r.getChannelFound());
        assertEquals(7L, r.getChannelId());
        assertTrue(r.getDeviceOnline());
        assertFalse(r.getChannelOnline());
        assertEquals(1, r.getSegments().size());
        assertEquals(1L, r.getSegments().get(0).getRecordId());
    }

    private static VideoEvidenceProbeReqDTO req(String device, String channel) {
        VideoEvidenceProbeReqDTO.Item item = new VideoEvidenceProbeReqDTO.Item();
        item.setDeviceCode(device);
        item.setChannelCode(channel);
        item.setStartTime(T.minusSeconds(10));
        item.setEndTime(T.plusSeconds(10));
        VideoEvidenceProbeReqDTO req = new VideoEvidenceProbeReqDTO();
        req.setItems(List.of(item));
        return req;
    }

    private static VideoChannelDO channel(Long id, String source, String gb) {
        VideoChannelDO c = new VideoChannelDO();
        c.setId(id);
        c.setTenantId(1L);
        c.setSourceChannelId(source);
        c.setGbChannelId(gb);
        return c;
    }

}
