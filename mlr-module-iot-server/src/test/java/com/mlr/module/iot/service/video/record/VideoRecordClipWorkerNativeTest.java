package com.mlr.module.iot.service.video.record;

import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import cn.nqkj.mlr.runtime.web.CanonicalJson;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

/** 仅使用本地隔离的合成录像，验证 IoT 客户端与实际裁剪进程的完整协议。 */
@EnabledIfEnvironmentVariable(named = "MLR_TEST_CLIP_WORKER", matches = ".+")
class VideoRecordClipWorkerNativeTest {
    private static final String KEY = "rtp/camera/day/original.mp4";
    private static final String TOKEN = "clip-test-only-tenant-124-" + "x".repeat(32);

    @TempDir Path temp;

    @Test
    void rendersExactWindowWithNativeWorkerAndRejectsStaleArchiveSize() throws Exception {
        Path workerBin = executable("MLR_TEST_CLIP_WORKER");
        Path ffmpeg = executable("MLR_TEST_FFMPEG");
        Path ffprobe = executable("MLR_TEST_FFPROBE");
        Path archive = Files.createDirectory(temp.resolve("archive"));
        Path scratch = Files.createDirectory(temp.resolve("scratch"));
        Path source = archive.resolve(KEY);
        Files.createDirectories(source.getParent());
        run(List.of(ffmpeg.toString(), "-v", "error", "-nostdin", "-f", "lavfi", "-i",
                "color=red:s=160x90:r=25:d=1", "-f", "lavfi", "-i", "color=blue:s=160x90:r=25:d=1",
                "-filter_complex", "[0:v][1:v]concat=n=2:v=1:a=0[v]", "-map", "[v]", "-c:v", "libx264",
                "-threads", "1", "-pix_fmt", "yuv420p", source.toString()));
        assertTrue(Files.size(source) > 0L);

        Path tokenFile = Files.writeString(temp.resolve("worker-token"), TOKEN);
        Path log = temp.resolve("worker.log");
        int port = freeLoopbackPort();
        var builder = new ProcessBuilder(workerBin.toString()).redirectErrorStream(true).redirectOutput(log.toFile());
        var config = builder.environment();
        config.put("MLR_CLIP_WORKER_LISTEN_ADDR", "127.0.0.1:" + port);
        config.put("MLR_CLIP_WORKER_ARCHIVE", archive.toString());
        config.put("MLR_CLIP_WORKER_SCRATCH", scratch.toString());
        config.put("MLR_CLIP_WORKER_TOKEN_FILE", tokenFile.toString());
        config.put("MLR_CLIP_WORKER_FFMPEG", ffmpeg.toString());
        config.put("MLR_CLIP_WORKER_FFPROBE", ffprobe.toString());
        config.put("MLR_CLIP_WORKER_FFMPEG_SHA256", sha256(ffmpeg));
        config.put("MLR_CLIP_WORKER_FFPROBE_SHA256", sha256(ffprobe));
        Process nativeWorker = builder.start();
        try {
            awaitLoopback(nativeWorker, port, log);
            var props = new VideoRuntimeProperties();
            props.setEnabled(true);
            var node = new VideoRuntimeProperties.ExactClipWorker();
            node.setBaseUrl("http://127.0.0.1:" + port);
            node.setArchiveRoot("/recording/archive");
            node.setToken(TOKEN);
            props.getRecordClipWorkers().put(9L, node);

            try (var client = new VideoRecordClipWorker(props)) {
                assertTrue(client.available(9L, "/recording/archive"));
                byte[] video = client.render(124L, 9L, 2_001L, 2_434L,
                        List.of(new VideoRecordClipWorker.Input(KEY, 1_000L, 3_000L, Files.size(source))));
                Path output = Files.write(temp.resolve("exact.mp4"), video);
                var probe = CanonicalJson.strictTree(run(List.of(ffprobe.toString(), "-v", "error",
                        "-show_entries", "stream=codec_name,codec_type,duration,nb_frames", "-of", "json",
                        output.toString()))).path("streams");
                assertEquals(1, probe.size());
                assertEquals("h264", probe.get(0).path("codec_name").asString());
                assertEquals(10, Integer.parseInt(probe.get(0).path("nb_frames").asString()));
                assertEquals(0.4, Double.parseDouble(probe.get(0).path("duration").asString()), 0.00001);
                byte[] pixels = run(List.of(ffmpeg.toString(), "-v", "error", "-nostdin", "-i",
                        output.toString(), "-vf", "scale=1:1", "-pix_fmt", "rgb24", "-f", "rawvideo", "-"));
                assertEquals(30, pixels.length);
                for (int i = 0; i < pixels.length; i += 3) {
                    assertTrue((pixels[i] & 255) < 50 && (pixels[i + 1] & 255) < 50
                            && (pixels[i + 2] & 255) > 180, "输出包含过车区间之前的红色帧");
                }
                long staleSize = Files.size(source) + 1;
                assertThrows(ResponseStatusException.class, () -> client.render(124L, 9L, 2_001L, 2_434L,
                        List.of(new VideoRecordClipWorker.Input(KEY, 1_000L, 3_000L, staleSize))));
            }
        } finally {
            stop(nativeWorker);
        }
    }

    private byte[] run(List<String> args) throws Exception {
        Path stdout = Files.createTempFile(temp, "tool-output-", ".bin");
        Path stderr = Files.createTempFile(temp, "tool-error-", ".log");
        Process tool = new ProcessBuilder(args).redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
        try {
            assertTrue(tool.waitFor(15, TimeUnit.SECONDS), "本地媒体测试命令超时");
            assertEquals(0, tool.exitValue(), () -> readLog(stderr));
            return Files.readAllBytes(stdout);
        } finally {
            stop(tool);
        }
    }

    private static Path executable(String variable) {
        String value = System.getenv(variable);
        assertNotNull(value, variable);
        Path path = Path.of(value);
        assertTrue(path.isAbsolute() && Files.isRegularFile(path), variable);
        return path;
    }

    private static int freeLoopbackPort() throws IOException {
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        }
    }

    private static void awaitLoopback(Process process, int port, Path log) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (process.isAlive() && System.nanoTime() < deadline) {
            try (var socket = new Socket("127.0.0.1", port)) {
                return;
            } catch (IOException notReady) {
                Thread.sleep(25);
            }
        }
        fail("裁剪工作器未启动：" + readLog(log));
    }

    private static void stop(Process process) throws InterruptedException {
        if (!process.isAlive()) return;
        process.destroy();
        if (!process.waitFor(3, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            process.waitFor(3, TimeUnit.SECONDS);
        }
    }

    private static String sha256(Path path) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var source = new DigestInputStream(Files.newInputStream(path), digest)) {
            source.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String readLog(Path log) {
        try {
            return Files.readString(log);
        } catch (IOException missing) {
            return missing.getClass().getSimpleName();
        }
    }
}
