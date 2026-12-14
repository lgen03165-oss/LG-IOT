package com.mlr.module.iot.service.video.runtime;

import static org.junit.jupiter.api.Assertions.*;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

/** 使用本机假媒体HTTP服务验证真实客户端参数与失败处理，不代表实机联调。 */
class VideoZlmClientTest {
    @Test void sourceAbsenceAcceptsNativeEmptyResponseButNeverNodeFailure() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start(); var client = new VideoZlmClient(new VideoRuntimeProperties()); var node = transcodeNode(server);
            server.enqueue(transcodeResponse("{\"code\":0}"));
            assertTrue(client.sourceAbsent(node, "app-talk", "mic-test"));
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":[]}"));
            assertTrue(client.sourceAbsent(node, "app-talk", "mic-test"));
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":null}"));
            assertThrows(RuntimeException.class, () -> client.sourceAbsent(node, "app-talk", "mic-test"));
            server.enqueue(transcodeResponse("{\"code\":-1}"));
            assertThrows(RuntimeException.class, () -> client.sourceAbsent(node, "app-talk", "mic-test"));
        }
    }
    @Test
    void sourceAbsenceCanFilterByHookSchema() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            server.enqueue(transcodeResponse("{\"code\":0}"));
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            assertTrue(client.sourceAbsent(transcodeNode(server), "rtp", "camera", "rtsp"));
            var request = server.takeRequest();
            assertEquals("/index/api/getMediaList", request.getPath());
            assertTrue(request.getBody().readUtf8().contains("schema=rtsp"));
        }
    }

    @Test void microphoneAudioUsesNegotiatedLocalPortAndRawPcma() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start(); var client = new VideoZlmClient(new VideoRuntimeProperties());
            server.enqueue(transcodeResponse("{\"code\":0,\"local_port\":32001}"));
            client.startMicrophoneRtp(transcodeNode(server), "app-talk", "mic-test", "12345", "192.168.1.41", 15066, true, 32001);
            String request = server.takeRequest().getBody().readUtf8();
            assertTrue(request.contains("src_port=32001")); assertTrue(request.contains("pt=8"));
            assertTrue(request.contains("use_ps=0")); assertTrue(request.contains("only_audio=1"));
        }
    }
    @Test
    void recordingRequestsIncludeRequiredMediaVhost() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            var node = transcodeNode(server);
            server.enqueue(transcodeResponse("{\"code\":0,\"result\":true}"));
            server.enqueue(transcodeResponse("{\"code\":0,\"status\":true}"));
            server.enqueue(transcodeResponse("{\"code\":0,\"result\":true}"));
            client.startRecord(node, "rtp", "camera", 0);
            assertTrue(client.isRecording(node, "rtp", "camera"));
            client.stopRecord(node, "rtp", "camera");
            for (int i = 0; i < 3; i++) {
                var request = server.takeRequest();
                assertTrue(request.getBody().readUtf8().contains("vhost=__defaultVhost__"));
            }
        }
    }
    @Test
    void snapshotUsesNodeInternalRtspPortInsteadOfPublishedClientPort() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            var node = transcodeNode(server).setRtspPort(18554);
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":[{\"rtsp.port\":\"8554\"}]}"));
            byte[] jpeg = snapshotJpeg(false);
            server.enqueue(new MockResponse().setHeader("Content-Type", "image/jpeg").setBody(new okio.Buffer().write(jpeg)));
            assertArrayEquals(jpeg, client.snapshot(node, "rtp", "test-stream", 5, "test-token"));
            assertEquals("/index/api/getServerConfig", server.takeRequest().getPath());
            var request = server.takeRequest();
            assertEquals("rtsp://127.0.0.1:8554/rtp/test-stream?token=test-token", request.getRequestUrl().queryParameter("url"));
        }
    }

    @Test
    void snapshotRejectsDecodableGreyFrameWithNoPicture() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":[{\"rtsp.port\":\"8554\"}]}"));
            server.enqueue(new MockResponse().setHeader("Content-Type", "image/jpeg")
                    .setBody(new okio.Buffer().write(snapshotJpeg(true))));
            assertThrows(ServiceException.class,
                    () -> client.snapshot(transcodeNode(server), "rtp", "test-stream", 5, "test-token"));
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MLR_TEST_FFMPEG", matches = ".+")
    void recordingCoverReadsAuthorizedHttpMp4AndReturnsJpeg(@TempDir Path dir) throws Exception {
        Path source = dir.resolve("recording.mp4");
        // 使用本地合成录像验证 HTTP 取帧，覆盖 RTSP 专用参数曾导致的封面失败。
        Process ffmpeg = new ProcessBuilder(System.getenv("MLR_TEST_FFMPEG"), "-nostdin", "-v", "error",
                "-f", "lavfi", "-i", "testsrc2=size=160x90:rate=5:duration=1", "-c:v", "mpeg4",
                "-movflags", "+faststart", source.toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            assertTrue(ffmpeg.waitFor(10, TimeUnit.SECONDS));
            assertEquals(0, ffmpeg.exitValue());
        } finally {
            ffmpeg.destroyForcibly();
        }

        byte[] mp4 = Files.readAllBytes(source);
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            server.enqueue(new MockResponse().setResponseCode(206).setHeader("Content-Type", "video/mp4")
                    .setHeader("Content-Range", "bytes 0-" + (mp4.length - 1) + "/" + mp4.length)
                    .setBody(new okio.Buffer().write(mp4)));
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            var file = server.url("/archive/recording.mp4?token=test-file-ticket").uri();
            var node = transcodeNode(server).setApiHost(file.getHost());
            byte[] jpeg = client.recordCover(node, file);
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
            assertNotNull(image);
            assertEquals(480, image.getWidth());
            assertEquals(270, image.getHeight());
            var request = server.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull(request);
            assertEquals("/archive/recording.mp4?token=test-file-ticket", request.getPath());
        }
    }

    private byte[] snapshotJpeg(boolean flat) throws IOException {
        BufferedImage frame = new BufferedImage(128, 72, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < frame.getHeight(); y++) {
            for (int x = 0; x < frame.getWidth(); x++) {
                // 分别覆盖有层次的暗场，以及缺失参考帧时输出的近纯灰。
                int level = flat ? 128 + (x + y) % 3 : x / 2;
                frame.setRGB(x, y, level * 0x010101);
            }
        }
        var jpeg = new ByteArrayOutputStream();
        ImageIO.write(frame, "jpeg", jpeg);
        return jpeg.toByteArray();
    }

    @Test
    void missingInternalRtspConfigDoesNotFallBackToPublishedPort() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":[{}]}"));
            assertThrows(ServiceException.class, () -> new VideoZlmClient(new VideoRuntimeProperties()).snapshot(transcodeNode(server), "rtp", "test-stream", 5, "test-token"));
            assertEquals(1, server.getRequestCount());
        }
    }

    @Test
    void recordingSourceAbsenceRequiresSuccessfulExplicitEmptyList() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            var node = transcodeNode(server);
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":[]}"));
            assertTrue(client.recordingSourceAbsent(node, "rtp", "下载代次"));
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":[{\"stream\":\"下载代次\"}]}"));
            assertFalse(client.recordingSourceAbsent(node, "rtp", "下载代次"));
            for (String body : java.util.List.of("{\"code\":0}",
                    "{\"code\":0,\"data\":{}}", "{\"code\":-1,\"data\":[]}")) {
                server.enqueue(transcodeResponse(body));
                assertThrows(ServiceException.class,
                        () -> client.recordingSourceAbsent(node, "rtp", "下载代次"));
            }
        }
    }
    private VideoMediaServerDO transcodeNode(MockWebServer server) {
        return new VideoMediaServerDO().setApiHost("127.0.0.1").setApiPort(server.getPort())
                .setSecret("test-secret").setRtspPort(8554).setRtmpPort(1935);
    }

    private MockResponse transcodeResponse(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }

    /** 验证真实表单契约及返回的节点任务键。 */
    @Test
    void transcodeCreationReturnsNodeKeyAndUsesRestrictedForm() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":{\"key\":\"actual-key\"}}"));
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            assertEquals("actual-key", client.addTranscodeSource(transcodeNode(server),
                    "rtsp://127.0.0.1:8554/rtp/source?token=test-play",
                    "rtmp://127.0.0.1:1935/rtp/output?token=test-publish"));
            var request = server.takeRequest();
            assertEquals("/index/api/addFFmpegSource", request.getPath());
            String form = java.net.URLDecoder.decode(request.getBody().readUtf8(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(form.contains("timeout_ms=10000"));
            assertTrue(form.contains("enable_hls=0"));
            assertTrue(form.contains("enable_mp4=0"));
            assertTrue(form.contains("dst_url=rtmp://127.0.0.1:1935/rtp/output?token=test-publish"));
        }
    }

    /** 拒绝外部地址、错误端口、应用和无鉴权目标，且不发送网络请求。 */
    @Test
    void transcodeRejectsUntrustedUrlsBeforeNetwork() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            var node = transcodeNode(server);
            for (String dst : java.util.List.of("rtmp://example.test:1935/rtp/out?token=t",
                    "rtmp://127.0.0.1:1936/rtp/out?token=t", "rtmp://127.0.0.1:1935/live/out?token=t",
                    "rtmp://127.0.0.1:1935/rtp/out", "rtmp://127.0.0.1:1935/rtp/../out?token=t")) {
                assertThrows(ServiceException.class, () -> client.addTranscodeSource(node,
                        "rtsp://127.0.0.1:8554/rtp/source?token=test-play", dst));
            }
            assertThrows(ServiceException.class, () -> client.addTranscodeSource(node,
                    "rtsp://external.test:8554/rtp/source", "rtmp://127.0.0.1:1935/rtp/out?token=t"));
            assertThrows(ServiceException.class, () -> client.addTranscodeSource(node,
                    "rtsp://127.0.0.1:8554/rtp/source", "rtmp://127.0.0.1:1935/rtp/out?token=t"));
            assertEquals(0, server.getRequestCount());
        }
    }

    /** 成功响应缺任务键仍然失败，不能将受理等同创建完成。 */
    @Test
    void transcodeCreationRequiresNonblankKey() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            for (String body : java.util.List.of("{\"code\":0}", "{\"code\":0,\"data\":{}}",
                    "{\"code\":0,\"data\":{\"key\":\" \"}}")) {
                server.enqueue(transcodeResponse(body));
                assertThrows(ServiceException.class, () -> client.addTranscodeSource(transcodeNode(server),
                        "rtsp://127.0.0.1:8554/rtp/source?token=test-play", "rtmp://127.0.0.1:1935/rtp/out?token=t"));
            }
        }
    }

    /** 恢复只匹配完整目标地址；重复和格式损坏不能冒充不存在。 */
    @Test
    void transcodeRecoveryRequiresUniqueExactDestinationAndValidList() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            var node = transcodeNode(server);
            String dst = "rtmp://127.0.0.1:1935/rtp/out?token=t";
            String item = "{\"key\":\"actual-key\",\"dst_url\":\"" + dst + "\"}";
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":[" + item + "]}"));
            assertEquals("actual-key", client.findTranscodeKey(node, dst));
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":[]}"));
            assertNull(client.findTranscodeKey(node, dst));
            for (String body : java.util.List.of("{\"code\":0}", "{\"code\":-1}",
                    "{\"code\":0,\"data\":[" + item + "," + item + "]}")) {
                server.enqueue(transcodeResponse(body));
                assertThrows(ServiceException.class, () -> client.findTranscodeKey(node, dst));
            }
        }
    }

    /** 删除未确认时必须以成功查询证明不存在，错误查询或仍存在均保持失败。 */
    @Test
    void transcodeDeletionRequiresConfirmedAbsence() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            var node = transcodeNode(server);
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":{\"flag\":false}}"));
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":[]}"));
            assertDoesNotThrow(() -> client.deleteTranscodeSource(node, "actual-key"));
            assertEquals("/index/api/delFFmpegSource", server.takeRequest().getPath());
            assertEquals("/index/api/listFFmpegSource", server.takeRequest().getPath());
            server.enqueue(transcodeResponse("{\"code\":0,\"data\":{\"flag\":false}}"));
            server.enqueue(transcodeResponse("{\"code\":0}"));
            assertDoesNotThrow(() -> client.deleteTranscodeSource(node, "actual-key"));
            for (String body : java.util.List.of("{\"code\":-1}",
                    "{\"code\":0,\"data\":[{\"key\":\"actual-key\",\"dst_url\":\"rtmp://127.0.0.1:1935/rtp/out?token=t\"}]}")) {
                server.enqueue(transcodeResponse("{\"code\":0,\"data\":{\"flag\":false}}"));
                server.enqueue(transcodeResponse(body));
                assertThrows(ServiceException.class, () -> client.deleteTranscodeSource(node, "actual-key"));
            }
        }
    }

    @Test
    void alreadyStoppedRecordingIsConfirmedByCurrentMediaState() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("{\"code\":0,\"result\":false}"));
            server.enqueue(new MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("{\"code\":0,\"status\":false}"));
            server.start();
            var node = new VideoMediaServerDO().setApiHost("127.0.0.1")
                    .setApiPort(server.getPort()).setSecret("test-secret");
            assertDoesNotThrow(() -> new VideoZlmClient(new VideoRuntimeProperties()).stopRecord(node, "rtp", "stream"));
            assertEquals(2, server.getRequestCount());
        }
    }

    /** 停录未确认且状态查询失败时，不能当作已经停止。 */
    @Test
    void unconfirmedRecordStopRequiresSuccessfulStateCheck() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("{\"code\":0,\"result\":false}"));
            server.enqueue(new MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("{\"code\":-1}"));
            server.start();
            var node = new VideoMediaServerDO().setApiHost("127.0.0.1")
                    .setApiPort(server.getPort()).setSecret("test-secret");
            assertThrows(ServiceException.class,
                    () -> new VideoZlmClient(new VideoRuntimeProperties()).stopRecord(node, "rtp", "stream"));
        }
    }

    /** HTTP 与媒体接口受理成功不能冒充录像已开启。 */
    @Test
    void refusesUnsuccessfulRecordResult() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("{\"code\":0,\"result\":false}"));
            server.start();
            var node = new VideoMediaServerDO().setApiHost("127.0.0.1")
                    .setApiPort(server.getPort()).setSecret("test-secret");
            assertThrows(ServiceException.class,
                    () -> new VideoZlmClient(new VideoRuntimeProperties()).startRecord(node, "rtp", "stream", 0));
        }
    }

    @Test
    void opensRtpAndConnectsActiveModeUsingFormBody() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(
                    new MockResponse()
                            .setHeader("Content-Type", "application/json")
                            .setBody("{\"code\":0,\"port\":30000}"));
            server.enqueue(
                    new MockResponse()
                            .setHeader("Content-Type", "application/json")
                            .setBody("{\"code\":0}"));
            server.start();
            var node =
                    new VideoMediaServerDO()
                            .setApiHost("127.0.0.1")
                            .setApiPort(server.getPort())
                            .setSecret("test-secret");
            var client = new VideoZlmClient(new VideoRuntimeProperties());
            assertEquals(30000, client.open(node, "stream", "0123456789", "TCP-ACTIVE"));
            var request = server.takeRequest();
            assertEquals("/index/api/openRtpServer", request.getPath());
            String form = request.getBody().readUtf8();
            assertTrue(form.contains("tcp_mode=2"));
            assertTrue(form.contains("secret=test-secret"));
            client.connect(node, "stream", "127.0.0.1", 40000);
            assertEquals("/index/api/connectRtpServer", server.takeRequest().getPath());
        }
    }

    @Test
    void rejectsMediaErrorAndDoesNotFollowRedirect() throws Exception {
        try (MockWebServer server = new MockWebServer();
                MockWebServer other = new MockWebServer()) {
            other.start();
            server.enqueue(
                    new MockResponse()
                            .setResponseCode(302)
                            .setHeader("Location", other.url("/steal")));
            server.start();
            var node =
                    new VideoMediaServerDO()
                            .setApiHost("127.0.0.1")
                            .setApiPort(server.getPort())
                            .setSecret("test-secret");
            assertThrows(
                    ServiceException.class,
                    () ->
                            new VideoZlmClient(new VideoRuntimeProperties())
                                    .open(node, "stream", "0123456789", "UDP"));
            assertEquals(0, other.getRequestCount());
        }
    }

    @Test
    void rejectsHostInjectionBeforeNetwork() {
        var node =
                new VideoMediaServerDO()
                        .setApiHost("127.0.0.1/evil?key=x")
                        .setApiPort(80)
                        .setSecret("secret");
        assertThrows(
                ServiceException.class,
                () -> new VideoZlmClient(new VideoRuntimeProperties()).close(node, "stream"));
    }

    @Test
    void requiresAllAuthenticatedHooksBeforeAllocatingMedia() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            var props = new VideoRuntimeProperties();
            props.setHookBaseUrl("http://127.0.0.1:48191");
            props.setHookSecret("hook-test-key");
            String base = props.getHookBaseUrl() + "/rpc-api/iot/video/hook/4/";
            // Hub 依赖的全部回调都必须已配置：缺任何一个都会造成状态不准或资源不回收。
            var config = new java.util.LinkedHashMap<String, String>();
            config.put("hook.enable", "1");
            // 直接用真实的依赖清单造数据：手抄一份会在新增回调时悄悄漏掉，
            // 那时这个测试照常绿，而真实节点缺的那个回调永远不会被调用。
            for (String hook : VideoZlmClient.REQUIRED_HOOKS)
                config.put("hook." + hook, base + hook + "?hookKey=hook-test-key");
            // 缺推流鉴权回调时，媒体节点会接受任何人推上来的流，必须拒绝分配媒体。
            var missingOne = new java.util.LinkedHashMap<>(config);
            missingOne.remove("hook.on_publish");
            server.enqueue(
                    new MockResponse()
                            .setHeader("Content-Type", "application/json")
                            .setBody(
                                    com.mlr.framework.common.util.json.JsonUtils.toJsonString(
                                            java.util.Map.of(
                                                    "code",
                                                    0,
                                                    "data",
                                                    java.util.List.of(config)))));
            server.enqueue(
                    new MockResponse()
                            .setHeader("Content-Type", "application/json")
                            .setBody(
                                    com.mlr.framework.common.util.json.JsonUtils.toJsonString(
                                            java.util.Map.of(
                                                    "code",
                                                    0,
                                                    "data",
                                                    java.util.List.of(missingOne)))));
            server.start();
            var node =
                    new VideoMediaServerDO()
                            .setId(4L)
                            .setApiHost("127.0.0.1")
                            .setApiPort(server.getPort())
                            .setSecret("test-secret");
            var client = new VideoZlmClient(props);
            assertDoesNotThrow(() -> client.verifyHooks(node));
            assertThrows(ServiceException.class, () -> client.verifyHooks(node));
        }
    }

    @Test void fileHookRequiresExactExplicitConfigurationAndNeverWritesNode() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
        server.start();
        var properties = new VideoRuntimeProperties();
        properties.setHookBaseUrl("http://hub.test");
        properties.setHookSecret("01234567890123456789012345678901");
        var node = new VideoMediaServerDO().setId(3L).setAutoConfig(true).setApiHost("127.0.0.1").setApiPort(server.getPort()).setSecret("test-secret");
        var client = new VideoZlmClient(properties);
        String expected = "http://hub.test/rpc-api/iot/video/hook/3/on_http_access?hookKey=" + properties.getHookSecret();
        for (var config : java.util.List.of(java.util.Map.of("hook.enable", "1", "hook.on_http_access", ""),
                java.util.Map.of("hook.enable", "0", "hook.on_http_access", expected),
                java.util.Map.of("hook.enable", "1", "hook.on_http_access", expected + "错误"))) {
            server.enqueue(new MockResponse().setHeader("Content-Type", "application/json").setBody(cn.hutool.json.JSONUtil.toJsonStr(java.util.Map.of("code", 0, "data", java.util.List.of(config)))));
            assertThrows(ServiceException.class, () -> client.verifyRecordFileHook(node));
        }
        server.enqueue(new MockResponse().setHeader("Content-Type", "application/json").setBody(cn.hutool.json.JSONUtil.toJsonStr(java.util.Map.of("code", 0, "data", java.util.List.of(java.util.Map.of("hook.enable", "1", "hook.on_http_access", expected))))));
        assertDoesNotThrow(() -> client.verifyRecordFileHook(node));
        assertEquals(4, server.getRequestCount());
        for (int index = 0; index < 4; index++) assertEquals("/index/api/getServerConfig", server.takeRequest().getPath());
        }
    }
}
