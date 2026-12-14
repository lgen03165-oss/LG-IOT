package com.mlr.module.iot.service.video.record;

import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import cn.nqkj.mlr.runtime.web.CanonicalJson;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class VideoRecordClipWorkerTest {
    @Test
    void sendsOnlyConfiguredArchiveIdentityAndRejectsTamperedOutput() throws Exception {
        var properties = new VideoRuntimeProperties();
        properties.setEnabled(true);
        var incoming = new AtomicReference<String>();
        var requestBody = new AtomicReference<byte[]>();
        var tampered = new AtomicBoolean();
        byte[] mp4 = {0, 0, 0, 12, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'};
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/recording-clips", exchange -> {
            try (exchange) {
                incoming.set(exchange.getRequestMethod() + ":" + exchange.getRequestHeaders().getFirst("Authorization")
                        + ":" + exchange.getRequestHeaders().getFirst("X-Tenant-Id"));
                requestBody.set(exchange.getRequestBody().readAllBytes());
                var headers = exchange.getResponseHeaders();
                headers.set("Content-Type", "video/mp4");
                headers.set("X-Clip-Start-Time-Ms", "1000");
                headers.set("X-Clip-End-Time-Ms", "2000");
                headers.set("X-Clip-SHA256", tampered.get() ? "0".repeat(64) : VideoRecordClipWorker.sha256(mp4));
                exchange.sendResponseHeaders(200, mp4.length);
                exchange.getResponseBody().write(mp4);
            }
        });
        server.start();
        try (var worker = new VideoRecordClipWorker(properties)) {
            String token = "test-worker-token-".repeat(2);
            assertFalse(worker.available(9));
            var config = new VideoRuntimeProperties.ExactClipWorker();
            config.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            config.setToken(token);
            config.setArchiveRoot("/recording/archive");
            properties.getRecordClipWorkers().put(9L, config);
            assertTrue(worker.available(9));
            assertTrue(worker.available(9, "/recording/archive"));
            assertFalse(worker.available(9, "/different/archive"));
            assertFalse(worker.available(8));
            var source = new VideoRecordClipWorker.Input("rtp/channel/day/record.mp4", 0, 3000, 9_000L);
            assertArrayEquals(mp4, worker.render(124, 9, 1000, 2000, List.of(source)));
            assertEquals("POST:Bearer " + token + ":124", incoming.get());
            var payload = CanonicalJson.strictTree(requestBody.get());
            assertEquals("rtp/channel/day/record.mp4", payload.path("sources").get(0).path("archiveKey").asString());
            assertEquals(9_000L, payload.path("sources").get(0).path("sizeBytes").asLong());
            assertEquals(1000, payload.path("startTimeMs").asInt());
            tampered.set(true);
            assertThrows(ResponseStatusException.class, () -> worker.render(124, 9, 1000, 2000, List.of(source)));
        } finally {
            server.stop(0);
        }
    }
}
