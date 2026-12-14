package com.mlr.module.iot.service.video.camera;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.mlr.module.iot.service.video.runtime.*;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class VideoCameraAudioTest {
    @Test void tcpRtpBecomesOnlyPacedAudioBytesAndCloseConfirmsDevice() throws Exception {
        var props = new VideoRuntimeProperties(); props.setCameraAudioRelayHost("127.0.0.1");
        var connection = new VideoRuntimeProperties.CameraConnection();
        connection.setTenantId(124L); connection.setTalkVerified(true);
        props.getCameraConnections().put(3L, connection);
        var client = mock(VideoCameraClient.class);
        var output = mock(VideoCameraClient.AudioOutput.class);
        when(client.request(eq(connection), eq("GET"), anyString(), isNull())).thenReturn("<audioCompressionType>G.711alaw</audioCompressionType>");
        when(client.request(eq(connection), eq("PUT"), endsWith("/open"), isNull())).thenReturn("<sessionId>123</sessionId>");
        when(client.request(eq(connection), eq("PUT"), endsWith("/close"), isNull())).thenReturn("<statusCode>1</statusCode>");
        when(client.audioOutput(connection)).thenReturn(output);
        var service = new VideoCameraAudio(props, client, mock(VideoRuntimeStore.class));
        var op = new VideoOperation().setId("own").setTenantId(124L).setChannelId(3L).setSsrc("0200000001");
        var failure = new CountDownLatch(1);
        try {
            int port = service.prepare(op, new VideoMediaServerDO().setApiHost("127.0.0.1"), failure::countDown);
            assertEquals("123", op.getCameraAudioSessionId());
            byte[] pcm = new byte[800]; new Random(123).nextBytes(pcm);
            byte[] packet = packet(pcm);
            try (var sender = new Socket("127.0.0.1", port)) {
                var wire = new DataOutputStream(sender.getOutputStream()); wire.writeShort(packet.length); wire.write(packet); wire.flush();
                service.awaitAudio("own");
                verify(output, timeout(2000).times(5)).write(any());
                var bytes = org.mockito.ArgumentCaptor.forClass(byte[].class);
                verify(output, times(5)).write(bytes.capture());
                var actual = new ByteArrayOutputStream(); for (var frame : bytes.getAllValues()) actual.write(frame);
                assertArrayEquals(pcm, actual.toByteArray());
                service.stop(op);
                assertEquals(1, failure.getCount());
            }
            verify(client).request(connection, "PUT", "/ISAPI/System/TwoWayAudio/channels/1/close", null);
        } finally { service.close(); }
    }

    @Test void otherTenantOrUnverifiedConnectionCannotOpenAudio() {
        var props = new VideoRuntimeProperties(); var c = new VideoRuntimeProperties.CameraConnection();
        c.setTenantId(125L); c.setTalkVerified(true); props.getCameraConnections().put(3L, c);
        var client = mock(VideoCameraClient.class);
        var service = new VideoCameraAudio(props, client, mock(VideoRuntimeStore.class));
        try {
            var op = new VideoOperation().setChannelId(3L).setTenantId(124L);
            assertFalse(service.enabled(op));
            assertThrows(RuntimeException.class, () -> service.prepare(op, new VideoMediaServerDO(), () -> {}));
            verifyNoInteractions(client);
        } finally { service.close(); }
    }

    @Test void rtpChecksSessionCodecExtensionPaddingAndExactPayload() throws Exception {
        byte[] pcm = new byte[160]; Arrays.fill(pcm, (byte) 0xd5);
        byte[] packet = packet(pcm);
        assertArrayEquals(pcm, VideoCameraAudio.payload(packet, "0200000001"));
        assertThrows(IOException.class, () -> VideoCameraAudio.payload(packet, "0200000002"));
        packet[1] = 96; assertThrows(IOException.class, () -> VideoCameraAudio.payload(packet, "0200000001"));
        byte[] extended = new byte[12 + 8 + 160 + 4];
        System.arraycopy(packet(pcm), 0, extended, 0, 12); extended[0] = (byte) 0xb0;
        extended[15] = 1; System.arraycopy(pcm, 0, extended, 20, 160); extended[extended.length-1] = 4;
        assertArrayEquals(pcm, VideoCameraAudio.payload(extended, "0200000001"));
        extended[15] = 100; assertThrows(IOException.class, () -> VideoCameraAudio.payload(extended, "0200000001"));
    }

    private static byte[] packet(byte[] pcm) {
        byte[] result = new byte[12 + pcm.length]; result[0] = (byte) 0x80; result[1] = 8;
        ByteBuffer.wrap(result).putInt(8, 200000001); System.arraycopy(pcm, 0, result, 12, pcm.length); return result;
    }

    @Test void deviceAudioUsesDigestThenZeroLengthHeaderAndUnframedBytes() throws Exception {
        var client = new VideoCameraClient();
        try (var server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            var received = new CompletableFuture<byte[]>();
            Thread.ofVirtual().start(() -> {
                try {
                    try (var challenge = server.accept()) {
                        readHeader(challenge.getInputStream());
                        challenge.getOutputStream().write(("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Digest realm=\"camera\", nonce=\"nonce\", qop=\"auth\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes());
                    }
                    try (var audio = server.accept()) {
                        String header = readHeader(audio.getInputStream());
                        assertTrue(header.startsWith("PUT /ISAPI/System/TwoWayAudio/channels/1/audioData HTTP/1.1"));
                        assertTrue(header.contains("Content-Length: 0\r\n"));
                        assertTrue(header.contains("Authorization: Digest username=\"device-user\""));
                        assertFalse(header.contains("device-password"));
                        audio.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".getBytes());
                        received.complete(audio.getInputStream().readNBytes(160));
                    }
                } catch (Throwable ex) { received.completeExceptionally(ex); }
            });
            var c = new VideoRuntimeProperties.CameraConnection();
            c.setBaseUrl("http://127.0.0.1:"+server.getLocalPort()); c.setUsername("device-user"); c.setPassword("device-password");
            byte[] pcm = new byte[160]; Arrays.fill(pcm, (byte) 0x55);
            try (var output = client.audioOutput(c)) { output.write(pcm); assertArrayEquals(pcm, received.get(5, TimeUnit.SECONDS)); }
        } finally { client.close(); }
    }
    private static String readHeader(InputStream input) throws IOException {
        var bytes = new ByteArrayOutputStream(); int value;
        while (bytes.size() < 16384 && (value = input.read()) >= 0) {
            bytes.write(value); if (bytes.toString().endsWith("\r\n\r\n")) return bytes.toString();
        }
        throw new IOException("header");
    }
}
