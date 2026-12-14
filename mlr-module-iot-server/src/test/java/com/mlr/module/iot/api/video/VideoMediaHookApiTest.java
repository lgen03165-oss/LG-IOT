package com.mlr.module.iot.api.video;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.source.VideoStreamSourceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 媒体回调入口：离流回调的幂等处理。 */
class VideoMediaHookApiTest {

    private static final String STREAM = "34020000001320000088_34020000001320000008";

    private VideoRuntimeService service;
    private VideoMediaHookApi api;

    @BeforeEach
    void setup() {
        service = mock(VideoRuntimeService.class);
        api = new VideoMediaHookApi(service, mock(VideoStreamSourceService.class), mock(VideoPlatformRuntimeService.class));
    }

    private Map<String, Object> changed(boolean regist) {
        return Map.of("mediaServerId", "node-1", "schema", "rtsp", "app", "rtp", "stream", STREAM, "regist", regist);
    }

    /**
     * 平台主动停止时先关收流端口、释放流名，节点随后才发离流回调——这是正常时序，按幂等回成功。
     *
     * <p>dev 实机：此前每次停止都回 -1「回调认证或会话校验失败」，只制造噪音。
     */
    @Test
    void unregisterAfterSessionReleasedIsAcknowledged() {
        when(service.hasStreamOwner(STREAM)).thenReturn(false);
        assertEquals(0, api.stream(3L, "key", changed(false)).getBody().get("code"));
        verify(service, never()).validateHook(any(), anyLong(), any(), any(), any());
        verify(service, never()).mediaHook(any(), anyLong(), any(), any(), anyBoolean());
    }

    /** 会话还在时的离流是真中断，照常交给运行服务处理。 */
    @Test
    void unregisterOfLiveSessionIsStillHandled() {
        when(service.hasStreamOwner(STREAM)).thenReturn(true);
        assertEquals(0, api.stream(3L, "key", changed(false)).getBody().get("code"));
        verify(service).mediaHook("key", 3L, "rtp", STREAM, false);
    }

    /** 放宽只限离流：到流找不到会话照样拒绝，节点才会断开这路来路不明的流。 */
    @Test
    void registerWithoutSessionIsStillRejected() {
        when(service.hasStreamOwner(anyString())).thenReturn(false);
        doThrow(new ServiceException(404, "不存在")).when(service).validateHook(any(), anyLong(), any(), any(), any());
        assertEquals(-1, api.stream(3L, "key", changed(true)).getBody().get("code"));
    }

    /** 密钥不对时连离流也不认，不给未认证的调用方成功应答。 */
    @Test
    void unregisterWithWrongKeyIsRejected() {
        when(service.hasStreamOwner(STREAM)).thenReturn(false);
        doThrow(new ServiceException(403, "认证失败")).when(service).verifyHookNode(any(), anyLong(), any());
        var response = api.stream(3L, "wrong", changed(false));
        assertEquals(200, response.getStatusCode().value());
        assertEquals(-1, response.getBody().get("code"));
    }

    @Test void fileHookDeniesForgedNodeAndDuplicateTokenWithoutDirectoryCache() {
        var access = mock(com.mlr.module.iot.service.video.record.VideoRecordFileAccessService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(api, "fileAccess", access);
        var body = Map.<String, Object>of("mediaServerId", "node-1", "path", "/record/a.mp4",
                "file_path", "/opt/media/www/record/a.mp4", "is_dir", false, "params", "token=abc");
        var accepted = api.file(3L, "key", body);
        assertEquals("", accepted.get("err"));
        assertEquals(0, accepted.get("second"));
        verify(access).authorize(3L, "/record/a.mp4", "/opt/media/www/record/a.mp4", false, "abc");
        var duplicate = new java.util.HashMap<>(body);
        duplicate.put("params", "token=abc&token=def");
        org.junit.jupiter.api.Assertions.assertFalse(String.valueOf(api.file(3L, "key", duplicate).get("err")).isEmpty());
        doThrow(new ServiceException(403, "认证失败")).when(service).verifyHookNode("wrong", 3L, "node-1");
        org.mockito.Mockito.clearInvocations(access);
        var denied = api.file(3L, "wrong", body);
        org.junit.jupiter.api.Assertions.assertFalse(String.valueOf(denied.get("err")).isEmpty());
        assertEquals(0, denied.get("second"));
        org.mockito.Mockito.verifyNoInteractions(access);
    }
}
