package com.mlr.module.iot.service.video.camera;

import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VideoCameraSnapshotTest {
    @Test
    void readsBinaryJpegThroughRegisteredDigestConnectionAndRejectsInvalidImages() throws Exception {
        byte[] jpeg;
        try (var output = new java.io.ByteArrayOutputStream()) {
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2, 2,
                    java.awt.image.BufferedImage.TYPE_INT_RGB), "jpg", output);
            jpeg = output.toByteArray();
        }
        var response = new AtomicReference<>(jpeg);
        var authorization = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ISAPI/Streaming/channels/201/picture", exchange -> {
            String header = exchange.getRequestHeaders().getFirst("Authorization");
            if (header == null) {
                exchange.getResponseHeaders().add("WWW-Authenticate", "Digest realm=\"camera\", nonce=\"test\", qop=\"auth\"");
                exchange.sendResponseHeaders(401, -1);
            } else {
                authorization.set(header);
                byte[] bytes = response.get();
                exchange.sendResponseHeaders(200, bytes.length);
                try { exchange.getResponseBody().write(bytes); } catch (java.io.IOException ignored) {}
            }
            exchange.close();
        });
        server.start();
        var client = new VideoCameraClient();
        try {
            var connection = new VideoRuntimeProperties.CameraConnection();
            connection.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            connection.setUsername("camera-test");
            connection.setPassword("test-password");
            connection.setChannel(2);
            assertArrayEquals(jpeg, client.snapshot(connection));
            assertTrue(authorization.get().startsWith("Digest "));
            assertFalse(authorization.get().contains("test-password"));
            for (byte[] invalid : new byte[][] {new byte[0], "<error/>".getBytes(),
                    java.util.Arrays.copyOf(jpeg, jpeg.length - 1), new byte[10 * 1024 * 1024 + 1]}) {
                response.set(invalid);
                assertThrows(RuntimeException.class, () -> client.snapshot(connection));
            }
            connection.setChannel(0);
            assertThrows(RuntimeException.class, () -> client.snapshot(connection));
        } finally {
            client.close();
            server.stop(0);
        }
    }
}
