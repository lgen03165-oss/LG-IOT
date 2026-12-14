package com.mlr.module.iot.service.video.camera;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.service.video.runtime.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 本人PCMA音频经私网媒体节点送至IoT，再按设备已验证的音频流协议发送；不落音频文件。 */
@Service
@RequiredArgsConstructor
public class VideoCameraAudio {
    private final VideoRuntimeProperties properties;
    private final VideoCameraClient client;
    private final VideoRuntimeStore store;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    public boolean enabled(VideoOperation op) {
        var c = properties.getCameraConnections().get(op.getChannelId());
        return c != null && c.isTalkVerified() && Objects.equals(c.getTenantId(), op.getTenantId());
    }
    public String relayHost() {
        String host = properties.getCameraAudioRelayHost();
        try {
            if (host == null || host.isBlank()) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            var address = InetAddress.getByName(host);
            if (!address.isSiteLocalAddress() && !address.isLoopbackAddress()) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            return address.getHostAddress();
        } catch (UnknownHostException ex) { throw exception(VIDEO_RUNTIME_UNAVAILABLE); }
    }

    /** 先打开设备及有界私网接收口，媒体节点随后连接；首段真实音频写入后才返回对讲成功。 */
    public int prepare(VideoOperation op, VideoMediaServerDO node, Runnable disconnected) {
        if (!enabled(op)) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        if (sessions.containsKey(op.getId())) throw exception(VIDEO_RUNTIME_BUSY);
        var connection = properties.getCameraConnections().get(op.getChannelId());
        String prefix = prefix(connection);
        ServerSocket listener = null;
        VideoCameraClient.AudioOutput output = null;
        try {
            Set<InetAddress> peers = Set.copyOf(Arrays.asList(InetAddress.getAllByName(node.getApiHost())));
            String codec = client.request(connection, "GET", prefix, null);
            if (!codec.contains("<audioCompressionType>G.711alaw</audioCompressionType>")) throw exception(VIDEO_OPERATION_UNSUPPORTED);
            listener = new ServerSocket();
            listener.bind(new InetSocketAddress(relayHost(), 0), 1); listener.setSoTimeout(5000);
            String opened = client.request(connection, "PUT", prefix + "/open", null);
            var session = java.util.regex.Pattern.compile("<sessionId>([0-9]{1,20})</sessionId>").matcher(opened);
            if (!session.find()) throw exception(VIDEO_MEDIA_FAILED);
            op.setCameraAudioSessionId(session.group(1)); store.save(op);
            output = client.audioOutput(connection);
            var relay = new Session(listener, output);
            sessions.put(op.getId(), relay);
            workers.submit(() -> receive(op, relay, peers, disconnected));
            return listener.getLocalPort();
        } catch (IOException | RuntimeException ex) {
            if (listener != null) try { listener.close(); } catch (IOException ignored) {}
            if (output != null) output.close();
            // 已打开设备的会话号已持久化，由原运行态停止流程确认关闭。
            throw exception(VIDEO_MEDIA_FAILED);
        }
    }

    public void awaitAudio(String id) {
        var session = sessions.get(id);
        if (session == null || session.closed) throw exception(VIDEO_MEDIA_FAILED);
        try { session.firstAudio.get(6, TimeUnit.SECONDS); if (session.closed) throw exception(VIDEO_MEDIA_FAILED); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw exception(VIDEO_MEDIA_FAILED); }
        catch (ExecutionException | TimeoutException ex) { throw exception(VIDEO_MEDIA_FAILED); }
    }

    private void receive(VideoOperation op, Session session, Set<InetAddress> peers, Runnable disconnected) {
        try (Socket source = session.listener.accept()) {
            session.source = source;
            if (!peers.contains(source.getInetAddress())) throw new IOException("媒体来源不匹配");
            source.setSoTimeout(5000);
            var input = new DataInputStream(source.getInputStream());
            long next = System.nanoTime();
            while (!session.closed) {
                int length = input.readUnsignedShort(); // RFC4571 TCP RTP帧长度
                if (length < 12 || length > 2048) throw new IOException("音频包长度无效");
                byte[] packet = input.readNBytes(length);
                if (packet.length != length) throw new EOFException();
                byte[] audio = payload(packet, op.getSsrc());
                for (int offset = 0; offset < audio.length; offset += 160) {
                    long wait = next - System.nanoTime();
                    if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
                    if (session.closed) return;
                    session.output.write(Arrays.copyOfRange(audio, offset, offset + 160));
                    session.firstAudio.complete(null);
                    next = Math.max(next + 20_000_000, System.nanoTime() - 100_000_000);
                }
            }
        } catch (IOException | InterruptedException | RuntimeException ex) {
            session.firstAudio.completeExceptionally(new IOException("设备对讲音频已断开"));
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            if (!session.closed) VideoRuntimeActor.run(op.getTenantId(), () -> { disconnected.run(); return null; });
        } finally { session.close(); }
    }

    /** 不接受视频、其他编解码或其他会话音频；正确去掉RTP扩展、CSRC及填充。 */
    static byte[] payload(byte[] packet, String ssrc) throws IOException {
        if (packet.length < 12 || (packet[0] & 0xc0) != 0x80 || (packet[1] & 0x7f) != 8)
            throw new IOException("音频格式无效");
        long actual = java.nio.ByteBuffer.wrap(packet, 8, 4).getInt() & 0xffffffffL;
        if (ssrc == null || actual != Long.parseLong(ssrc)) throw new IOException("音频会话不匹配");
        int offset = 12 + (packet[0] & 15) * 4;
        if ((packet[0] & 0x10) != 0) {
            if (offset + 4 > packet.length) throw new IOException("音频扩展无效");
            offset += 4 + ((packet[offset + 2] & 255) * 256 + (packet[offset + 3] & 255)) * 4;
        }
        int end = packet.length;
        if ((packet[0] & 0x20) != 0) {
            int padding = packet[end - 1] & 255;
            if (padding == 0) throw new IOException("音频填充无效");
            end -= padding;
        }
        int size = end - offset;
        if (size < 160 || size > 1440 || size % 160 != 0) throw new IOException("音频长度无效");
        return Arrays.copyOfRange(packet, offset, end);
    }

    public void stop(VideoOperation op) {
        var session = sessions.remove(op.getId());
        if (session != null) session.close();
        if (op.getCameraAudioSessionId() == null) return;
        var connection = properties.getCameraConnections().get(op.getChannelId());
        if (connection == null || !Objects.equals(connection.getTenantId(), op.getTenantId())) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        String result = client.request(connection, "PUT", prefix(connection) + "/close", null);
        if (!result.matches("(?s).*<statusCode>1</statusCode>.*")) throw exception(VIDEO_MEDIA_FAILED);
    }

    private static String prefix(VideoRuntimeProperties.CameraConnection c) {
        if (c.getChannel() < 1 || c.getChannel() > 256) throw exception(INVALID_ARGUMENT);
        return "/ISAPI/System/TwoWayAudio/channels/" + c.getChannel();
    }
    private static final class Session {
        final ServerSocket listener;
        final VideoCameraClient.AudioOutput output;
        final CompletableFuture<Void> firstAudio = new CompletableFuture<>();
        volatile Socket source;
        volatile boolean closed;
        Session(ServerSocket listener, VideoCameraClient.AudioOutput output) { this.listener = listener; this.output = output; }
        void close() {
            closed = true; output.close();
            firstAudio.completeExceptionally(new IOException("对讲已结束"));
            try { listener.close(); } catch (IOException ignored) {}
            if (source != null) try { source.close(); } catch (IOException ignored) {}
        }
    }
    @jakarta.annotation.PreDestroy void close() { sessions.values().forEach(Session::close); workers.shutdownNow(); }
}
