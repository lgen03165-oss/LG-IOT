package com.mlr.module.iot.service.video.record;

import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import cn.nqkj.mlr.runtime.web.BoundedBusinessHttp;
import cn.nqkj.mlr.runtime.web.CanonicalJson;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import static com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_EXACT_CLIP_UNAVAILABLE_MESSAGE;

@Component
public class VideoRecordClipWorker implements AutoCloseable {
    static final long MAX_OUTPUT_BYTES = 24L * 1024 * 1024;
    private static final String WORKER_PATH = "/internal/v1/recording-clips";
    private static final Duration TIMEOUT = Duration.ofSeconds(45);
    private final VideoRuntimeProperties properties;
    private final BoundedBusinessHttp http = new BoundedBusinessHttp("record-exact-clip-worker", 2, TIMEOUT);

    public VideoRecordClipWorker(VideoRuntimeProperties properties) {
        this.properties = properties;
    }

    boolean available(long nodeId) {
        return target(nodeId) != null;
    }

    boolean available(long nodeId, String archiveRoot) {
        var target = target(nodeId);
        return target != null && target.archiveRoot().equals(archiveRoot);
    }

    byte[] render(long tenant, long nodeId, long start, long end, List<Input> sources) {
        var target = target(nodeId);
        if (target == null) throw unavailable();
        var request = HttpRequest.newBuilder(target.uri().resolve(WORKER_PATH))
                .timeout(TIMEOUT)
                .header("Authorization", "Bearer " + target.token())
                .header("X-Tenant-Id", Long.toString(tenant))
                .header("Content-Type", "application/json")
                .header("Accept", "video/mp4")
                .POST(HttpRequest.BodyPublishers.ofString(CanonicalJson.write(new RenderRequest(start, end, sources)),
                        StandardCharsets.UTF_8))
                .build();
        var response = http.send(request, MAX_OUTPUT_BYTES);
        byte[] data = response.body();
        var headers = response.headers();
        if (response.statusCode() != 200 || data.length < 12
                || !headers.firstValue("Content-Type").orElse("").equalsIgnoreCase("video/mp4")
                || headers.firstValueAsLong("Content-Length").orElse(-1L) != data.length
                || !headers.firstValue("X-Clip-Start-Time-Ms").orElse("").equals(Long.toString(start))
                || !headers.firstValue("X-Clip-End-Time-Ms").orElse("").equals(Long.toString(end))
                || !headers.firstValue("X-Clip-SHA256").orElse("").equals(sha256(data))
                || data[4] != 'f' || data[5] != 't' || data[6] != 'y' || data[7] != 'p') {
            throw unavailable();
        }
        return data;
    }

    private Target target(long nodeId) {
        var config = properties.getRecordClipWorkers().get(nodeId);
        if (!properties.isEnabled() || config == null || config.getBaseUrl() == null
                || config.getArchiveRoot() == null || config.getToken() == null
                || !config.getToken().matches("[!-~]{32,512}")) return null;
        try {
            URI uri = URI.create(config.getBaseUrl());
            if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || (!uri.getRawPath().isEmpty() && !"/".equals(uri.getRawPath()))
                    || uri.getPort() == 0 || uri.getPort() > 65535) return null;
            String root = VideoRecordFileAccessService.canonicalPath(config.getArchiveRoot().replaceAll("/+$", ""));
            return new Target(uri, root, config.getToken());
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, VIDEO_EXACT_CLIP_UNAVAILABLE_MESSAGE);
    }

    @PreDestroy
    @Override
    public void close() {
        http.close();
    }

    record Input(String archiveKey, long startTimeMs, long endTimeMs, long sizeBytes) {}
    private record RenderRequest(long startTimeMs, long endTimeMs, List<Input> sources) {}
    private record Target(URI uri, String archiveRoot, String token) {
        @Override public String toString() { return Objects.toString(uri); }
    }
}
