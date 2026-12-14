package com.mlr.module.iot.service.video.camera;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import java.util.List;
import org.junit.jupiter.api.*;

class VideoCameraControlsTest {
    VideoCameraClient client = mock(VideoCameraClient.class);
    VideoRuntimeProperties props = new VideoRuntimeProperties();
    VideoCameraControls controls = new VideoCameraControls(props, mock(VideoChannelService.class), client);
    com.mlr.module.iot.service.video.runtime.VideoRuntimeService runtime = mock(com.mlr.module.iot.service.video.runtime.VideoRuntimeService.class);
    VideoRuntimeProperties.CameraConnection connection = new VideoRuntimeProperties.CameraConnection();
    @BeforeEach void setup() {
        TenantContextHolder.setTenantId(124L); props.setEnabled(true); connection.setTenantId(124L); props.getCameraConnections().put(3L, connection);
        org.springframework.test.util.ReflectionTestUtils.setField(controls, "runtime", runtime);
        when(runtime.presetQuery(3L)).thenReturn(new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO().setState("SUCCEEDED").setRecords(List.of(java.util.Map.of("PresetID", 1, "PresetName", "门口"), java.util.Map.of("PresetID", 2, "PresetName", "窗口"))));
        when(client.request(eq(connection), eq("GET"), endsWith("presets"), isNull())).thenReturn("<PTZPresetList xmlns=\"http://www.hikvision.com/ver20/XMLSchema\"><PTZPreset><id>1</id><presetName>门口</presetName></PTZPreset><PTZPreset><id>2</id><presetName>窗口</presetName></PTZPreset></PTZPresetList>");
        when(client.request(eq(connection), eq("GET"), contains("capabilities"), isNull())).thenReturn("{\"OneTimePatrolParamCap\":{\"patrolList\":{\"oneTimePatrolParam\":{\"@minSize\":2,\"@size\":16,\"presetID\":{\"@max\":16},\"seqSpeed\":{\"@min\":1,\"@max\":7},\"delay\":{\"@min\":15,\"@max\":3600}}}}}");
        when(client.request(eq(connection), eq("GET"), endsWith("/capabilities"), isNull())).thenReturn("<PTZChanelCap xmlns=\"http://www.hikvision.com/ver20/XMLSchema\"><PresetNameCap><presetNameSupport>false</presetNameSupport></PresetNameCap></PTZChanelCap>");
        when(client.request(eq(connection), eq("GET"), endsWith("OneTimePatrolParam?format=json"), isNull())).thenReturn("{\"patrolList\":[{\"patrolID\":1,\"oneTimePatrolParam\":[]}]}");
        when(client.request(eq(connection), eq("PUT"), anyString(), anyString())).thenReturn("{\"statusCode\":1}");
    }
    @AfterEach void clear() { TenantContextHolder.clear(); }
    @Test void deviceLimitsAndNamesArePreserved() {
        var state = controls.state(3L); assertEquals("门口", state.presets().getFirst().name()); assertEquals(15, state.limits().minDelay()); assertEquals(7, state.limits().maxSpeed());
    }
    @Test void verifiedGbDirectionControlDoesNotRequireVendorManagementConnection() {
        var channels = (VideoChannelService) org.springframework.test.util.ReflectionTestUtils.getField(controls, "channels");
        var channel = new com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO()
                .setId(68L).setDeviceId(3L).setSourceType("GB28181");
        channel.setTenantId(124L);
        when(channels.getChannel(68L)).thenReturn(channel);
        props.getMobilePtzVerifiedChannels().add(68L);
        var state = controls.state(68L);
        assertFalse(state.features().get("presets"));
        assertFalse(state.features().get("patrol"));
        assertFalse(state.features().get("calibration"));
        assertEquals(0, state.limits().maxPreset());
        verifyNoInteractions(client, runtime);
        props.getMobilePtzVerifiedChannels().clear();
        assertThrows(RuntimeException.class, () -> controls.state(68L));
        props.getMobilePtzVerifiedChannels().add(68L);
        TenantContextHolder.setTenantId(125L);
        assertThrows(RuntimeException.class, () -> controls.state(68L));
        verifyNoInteractions(client, runtime);
    }
    @Test void outOfRangeOrMissingPresetDoesNotMutateDevice() {
        assertThrows(RuntimeException.class, () -> controls.savePatrol(3L, List.of(new VideoCameraControls.Point(1, 1, 14), new VideoCameraControls.Point(2, 2, 15))));
        assertThrows(RuntimeException.class, () -> controls.savePatrol(3L, List.of(new VideoCameraControls.Point(1, 1, 15), new VideoCameraControls.Point(3, 2, 15))));
        verify(client, never()).request(any(), eq("PUT"), anyString(), any());
    }
    private void verifiedGbPresets() {
        var channels = (VideoChannelService) org.springframework.test.util.ReflectionTestUtils.getField(controls, "channels");
        var channel = new com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO()
                .setId(68L).setDeviceId(3L).setSourceType("GB28181");
        channel.setTenantId(124L);
        when(channels.getChannel(68L)).thenReturn(channel);
        props.getMobilePtzVerifiedChannels().add(68L);
        props.getMobilePresetVerifiedChannels().add(68L);
        when(runtime.frontEndControl(any())).thenReturn(new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO().setState("SUCCEEDED"));
    }
    private com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO gbPresetList(boolean populated) {
        return new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO().setState("SUCCEEDED")
                .setRecords(populated ? List.of(java.util.Map.of("PresetID", 1, "PresetName", "TPSEE_1")) : List.of());
    }
    @Test void verifiedGbPresetStateUsesRealNamesAndDoesNotClaimPatrol() {
        verifiedGbPresets(); when(runtime.presetQuery(68L)).thenReturn(gbPresetList(true));
        var state = controls.state(68L);
        assertEquals("TPSEE_1", state.presets().getFirst().name());
        assertTrue(state.features().get("presets")); assertFalse(state.features().get("patrol"));
        assertFalse(state.features().get("presetNaming")); assertEquals(255, state.limits().maxPreset());
        assertThrows(RuntimeException.class, () -> controls.savePatrol(68L, List.of()));
        verifyNoInteractions(client); verify(runtime, never()).frontEndControl(any());
    }
    @Test void gbPresetSaveAndDeleteRequireDeviceReadback() {
        verifiedGbPresets(); when(runtime.presetQuery(68L)).thenReturn(gbPresetList(false), gbPresetList(true));
        controls.savePreset(68L, 1, "位置1");
        verify(runtime).frontEndControl(argThat(req -> "PRESET_SET".equals(req.getCommand()) && req.getPresetId() == 1));
        when(runtime.presetQuery(68L)).thenReturn(gbPresetList(true), gbPresetList(true), gbPresetList(false));
        controls.preset(68L, 1, true);
        verify(runtime).frontEndControl(argThat(req -> "PRESET_DELETE".equals(req.getCommand()) && req.getPresetId() == 1));
        verifyNoInteractions(client);
    }
    @Test void gbPresetAckAloneDoesNotConfirmSaveOrDelete() {
        verifiedGbPresets(); when(runtime.presetQuery(68L)).thenReturn(gbPresetList(false));
        assertThrows(RuntimeException.class, () -> controls.savePreset(68L, 1, "位置1"));
        when(runtime.presetQuery(68L)).thenReturn(gbPresetList(true));
        assertThrows(RuntimeException.class, () -> controls.preset(68L, 1, true));
        verifyNoInteractions(client);
    }
    @Test void gbPresetControlsRejectUnverifiedCrossTenantAndOutOfProtocolRange() {
        verifiedGbPresets(); when(runtime.presetQuery(68L)).thenReturn(gbPresetList(false));
        assertThrows(RuntimeException.class, () -> controls.savePreset(68L, 256, "位置256"));
        props.getMobilePresetVerifiedChannels().clear();
        assertThrows(RuntimeException.class, () -> controls.savePreset(68L, 1, "位置1"));
        props.getMobilePresetVerifiedChannels().add(68L); TenantContextHolder.setTenantId(125L);
        assertThrows(RuntimeException.class, () -> controls.savePreset(68L, 1, "位置1"));
        verify(runtime, never()).frontEndControl(any()); verifyNoInteractions(client);
    }
    @Test void patrolUsesChosenOrderSpeedAndDelay() {
        controls.savePatrol(3L, List.of(new VideoCameraControls.Point(2, 3, 20), new VideoCameraControls.Point(1, 4, 30)));
        verify(client).request(eq(connection), eq("PUT"), endsWith("OneTimePatrolParam?format=json"), argThat(body -> body.contains("\"presetID\":2") && body.contains("\"seqSpeed\":3") && body.contains("\"delay\":20")));
    }
    @Test void wrongTenantCannotAccessConnection() {
        TenantContextHolder.setTenantId(125L); assertThrows(RuntimeException.class, () -> controls.state(3L)); verifyNoInteractions(client);
    }
    @Test void callingPresetUsesNativeGbControlWithoutHttp() {
        when(runtime.frontEndControl(any())).thenReturn(new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO().setState("SUCCEEDED"));
        controls.preset(3L, 1, false);
        verify(runtime).frontEndControl(argThat(req -> "PRESET_CALL".equals(req.getCommand()) && req.getPresetId() == 1));
        verifyNoInteractions(client);
    }
    @Test void unnamedPresetSaveUsesExistingGbControlAndReadback() {
        when(runtime.frontEndControl(any())).thenReturn(new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO().setState("SUCCEEDED"));
        controls.savePreset(3L, 1, "位置1");
        verify(runtime).frontEndControl(argThat(req -> "PRESET_SET".equals(req.getCommand()) && req.getPresetId() == 1));
        verify(client, never()).request(any(), eq("PUT"), anyString(), any());
    }
}
