package com.mlr.module.iot.service.video.camera;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties.CameraConnection;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** 固定设备连接的Digest接入；不接受客户端地址，不跟随跳转或输出设备凭据。 */
@Component
public class VideoCameraClient {
    private final java.util.concurrent.ScheduledExecutorService closer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "camera-request-timeout"); t.setDaemon(true); return t;
    });
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public String request(CameraConnection connection, String method, String path, String body) {
        try (var stream = open(connection, method, path, body)) {
            var timeout = closer.schedule(() -> { try { stream.close(); } catch (java.io.IOException ignored) {} }, 8, java.util.concurrent.TimeUnit.SECONDS);
            try {
                byte[] bytes = stream.readNBytes(262145);
                if (bytes.length > 262144) throw exception(VIDEO_MEDIA_FAILED);
                return new String(bytes, StandardCharsets.UTF_8);
            } finally { timeout.cancel(false); }
        } catch (java.io.IOException ex) { throw exception(VIDEO_MEDIA_FAILED); }
    }

    /** 读取设备当前画面，不申请观看或启动视频流；响应按图片大小和读取时间限界。 */
    public byte[] snapshot(CameraConnection connection) {
        if (connection.getChannel() < 1 || connection.getChannel() > 256) throw exception(INVALID_ARGUMENT);
        String path = "/ISAPI/Streaming/channels/" + (connection.getChannel() * 100 + 1) + "/picture";
        try (var stream = open(connection, "GET", path, null)) {
            var timeout = closer.schedule(() -> { try { stream.close(); } catch (java.io.IOException ignored) {} },
                    8, java.util.concurrent.TimeUnit.SECONDS);
            try {
                int limit = 10 * 1024 * 1024;
                byte[] bytes = stream.readNBytes(limit + 1);
                if (bytes.length < 4 || bytes.length > limit || bytes[0] != (byte) 0xff || bytes[1] != (byte) 0xd8
                        || bytes[bytes.length - 2] != (byte) 0xff || bytes[bytes.length - 1] != (byte) 0xd9)
                    throw exception(VIDEO_MEDIA_FAILED);
                return bytes;
            } finally { timeout.cancel(false); }
        } catch (java.io.IOException ex) { throw exception(VIDEO_MEDIA_FAILED); }
    }

    /** 调用方必须关闭事件流；地址与Digest身份仍限定在服务端登记的设备。 */
    public java.io.InputStream open(CameraConnection connection, String method, String path, String body) {
        URI base = base(connection, path);
        try {
            URI target = base.resolve(path);
            var response = send(target, method, body, null);
            if (response.statusCode() == 401) {
                String challenge = response.headers().firstValue("WWW-Authenticate").orElse("");
                response.body().close();
                response = send(target, method, body, authorization(connection, method, path, challenge));
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                response.body().close();
                throw exception(VIDEO_MEDIA_FAILED);
            }
            return response.body();
        } catch (java.io.IOException | InterruptedException ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            throw exception(VIDEO_MEDIA_FAILED);
        }
    }

    /** 设备要求Content-Length:0后在同一连接连续接收G.711字节，普通HTTP有限请求不会播放。 */
    public AudioOutput audioOutput(CameraConnection connection) {
        if (connection.getChannel() < 1 || connection.getChannel() > 256) throw exception(INVALID_ARGUMENT);
        String path = "/ISAPI/System/TwoWayAudio/channels/" + connection.getChannel() + "/audioData";
        URI base = base(connection, path);
        java.net.Socket socket = null;
        try {
            var challenge = send(base.resolve(path), "PUT", null, null);
            String auth;
            try {
                if (challenge.statusCode() != 401) throw exception(VIDEO_MEDIA_FAILED);
                auth = authorization(connection, "PUT", path, challenge.headers().firstValue("WWW-Authenticate").orElse(""));
            } finally { challenge.body().close(); }
            int port = base.getPort() > 0 ? base.getPort() : "https".equals(base.getScheme()) ? 443 : 80;
            if ("https".equals(base.getScheme())) {
                var secure = (javax.net.ssl.SSLSocket) javax.net.ssl.SSLSocketFactory.getDefault().createSocket();
                var parameters = secure.getSSLParameters(); parameters.setEndpointIdentificationAlgorithm("HTTPS");
                secure.setSSLParameters(parameters); socket = secure;
            } else socket = new java.net.Socket();
            socket.connect(new java.net.InetSocketAddress(base.getHost(), port), 5000);
            socket.setSoTimeout(8000); socket.setTcpNoDelay(true);
            var output = socket.getOutputStream();
            output.write(("PUT " + path + " HTTP/1.1\r\nHost: " + base.getRawAuthority()
                    + "\r\nAuthorization: " + auth + "\r\nContent-Type: application/octet-stream"
                    + "\r\nContent-Length: 0\r\nConnection: keep-alive\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            output.flush();
            var header = new java.io.ByteArrayOutputStream();
            int state = 0, value;
            while (header.size() < 16384 && (value = socket.getInputStream().read()) >= 0) {
                header.write(value);
                state = value == (state % 2 == 0 ? '\r' : '\n') ? state + 1 : value == '\r' ? 1 : 0;
                if (state == 4) break;
            }
            String status = header.toString(StandardCharsets.ISO_8859_1);
            if (state != 4 || !(status.startsWith("HTTP/1.1 200 ") || status.startsWith("HTTP/1.0 200 ")))
                throw exception(VIDEO_MEDIA_FAILED);
            return new AudioOutput(socket);
        } catch (java.io.IOException | InterruptedException | RuntimeException ex) {
            if (socket != null) try { socket.close(); } catch (java.io.IOException ignored) {}
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            throw exception(VIDEO_MEDIA_FAILED);
        }
    }

    public final class AudioOutput implements AutoCloseable {
        private final java.net.Socket socket;
        private AudioOutput(java.net.Socket socket) { this.socket = socket; }
        public void write(byte[] bytes) throws java.io.IOException {
            var timeout = closer.schedule(this::close, 5, java.util.concurrent.TimeUnit.SECONDS);
            try { socket.getOutputStream().write(bytes); socket.getOutputStream().flush(); }
            finally { timeout.cancel(false); }
        }
        @Override public void close() { try { socket.close(); } catch (java.io.IOException ignored) {} }
    }

    private static URI base(CameraConnection connection, String path) {
        URI base = URI.create(connection.getBaseUrl());
        if (!Set.of("http", "https").contains(base.getScheme()) || base.getHost() == null
                || base.getRawUserInfo() != null || base.getRawQuery() != null || base.getRawFragment() != null
                || !Set.of("", "/").contains(base.getPath()) || !path.startsWith("/ISAPI/")
                || connection.getUsername() == null || connection.getPassword() == null)
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        return base;
    }

    private static String authorization(CameraConnection connection, String method, String path, String challenge) {
        Map<String, String> fields = new HashMap<>();
        var matcher = Pattern.compile("(\\w+)=(?:\"([^\"]*)\"|([^,\\s]+))").matcher(challenge);
        while (matcher.find()) fields.put(matcher.group(1), matcher.group(2) == null ? matcher.group(3) : matcher.group(2));
        if (!challenge.startsWith("Digest ") || !fields.containsKey("nonce") || !fields.containsKey("realm")
                || !"MD5".equalsIgnoreCase(fields.getOrDefault("algorithm", "MD5"))
                || !Arrays.asList(fields.getOrDefault("qop", "auth").split(",")).contains("auth"))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        String cnonce = UUID.randomUUID().toString().replace("-", "");
        String digest = md5(md5(connection.getUsername() + ":" + fields.get("realm") + ":" + connection.getPassword())
                + ":" + fields.get("nonce") + ":00000001:" + cnonce + ":auth:" + md5(method + ":" + path));
        String result = "Digest username=\"" + quote(connection.getUsername()) + "\", realm=\"" + quote(fields.get("realm"))
                + "\", nonce=\"" + quote(fields.get("nonce")) + "\", uri=\"" + quote(path) + "\", response=\"" + digest
                + "\", qop=auth, nc=00000001, cnonce=\"" + cnonce + "\"";
        if (fields.containsKey("opaque")) result += ", opaque=\"" + quote(fields.get("opaque")) + "\"";
        return result;
    }

    private HttpResponse<java.io.InputStream> send(URI uri, String method, String body, String authorization)
            throws java.io.IOException, InterruptedException {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) request.header("Content-Type", body.trim().startsWith("{") ? "application/json" : "application/xml; charset=UTF-8");
        if (authorization != null) request.header("Authorization", authorization);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
    }

    private static String quote(String text) {
        if (text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0 || text.indexOf('"') >= 0 || text.indexOf('\\') >= 0)
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        return text;
    }
    private static String md5(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    @jakarta.annotation.PreDestroy void close() { closer.shutdownNow(); }
}
