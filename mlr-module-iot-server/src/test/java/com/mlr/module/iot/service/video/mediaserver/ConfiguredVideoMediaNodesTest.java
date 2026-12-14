package com.mlr.module.iot.service.video.mediaserver;

import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerSaveReqVO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** YAML 已登记节点更新配置时保留数据库主键和引用。 */
class ConfiguredVideoMediaNodesTest {

    @Test
    void preservesExistingNodeId() {
        var config = new VideoMediaServerSaveReqVO().setNodeCode("zlm-1").setName("新节点名称");
        var properties = new VideoRuntimeProperties().setMediaNodes(List.of(config));
        var service = mock(VideoMediaServerService.class);
        when(service.getMediaServerByNodeCode("zlm-1")).thenReturn(new VideoMediaServerDO().setId(12L));
        var validator = mock(Validator.class);
        when(validator.validate(config)).thenReturn(Set.of());
        var runner = new ConfiguredVideoMediaNodes();
        ReflectionTestUtils.setField(runner, "properties", properties);
        ReflectionTestUtils.setField(runner, "mediaServers", service);
        ReflectionTestUtils.setField(runner, "validator", validator);

        runner.run(new DefaultApplicationArguments());

        var saved = ArgumentCaptor.forClass(VideoMediaServerSaveReqVO.class);
        verify(service).updateMediaServer(saved.capture());
        assertEquals(12L, saved.getValue().getId());
        assertEquals("新节点名称", saved.getValue().getName());
        assertNull(config.getId());
    }

    @Test
    void skipsUnchangedNodeOnRestartWhenSecretIsOmitted() {
        var config = new VideoMediaServerSaveReqVO().setNodeCode("zlm-1").setName("直播节点")
                .setApiHost("media").setStreamHost("video.example.com").setHttpsPort(19443);
        var current = new VideoMediaServerDO().setId(12L).setNodeCode("zlm-1").setName("直播节点")
                .setApiHost("media").setStreamHost("video.example.com").setHttpsPort(19443)
                .setType("zlm").setApiPort(80).setRtpEnabled(true).setRecordDays(7)
                .setAutoConfig(false).setDefaultNode(false).setEnabled(true)
                .setSecret("stored-secret").setOnline(true);
        var service = mock(VideoMediaServerService.class);
        when(service.getMediaServerByNodeCode("zlm-1")).thenReturn(current);
        var validator = mock(Validator.class);
        when(validator.validate(config)).thenReturn(Set.of());
        var runner = new ConfiguredVideoMediaNodes();
        ReflectionTestUtils.setField(runner, "properties", new VideoRuntimeProperties().setMediaNodes(List.of(config)));
        ReflectionTestUtils.setField(runner, "mediaServers", service);
        ReflectionTestUtils.setField(runner, "validator", validator);

        runner.run(new DefaultApplicationArguments());

        verify(service, never()).updateMediaServer(any());
    }
}
