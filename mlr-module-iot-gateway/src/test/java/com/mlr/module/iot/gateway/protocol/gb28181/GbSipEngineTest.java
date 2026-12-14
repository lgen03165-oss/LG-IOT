package com.mlr.module.iot.gateway.protocol.gb28181;

import com.mlr.module.iot.core.video.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.*;
import static org.junit.jupiter.api.Assertions.*;

/** 真实本机 UDP/TCP 报文回归，无远端设备、数据库或媒体服务。 */
class GbSipEngineTest {
    private static final String DEVICE = "34020000001320000001";
    private static final String CHANNEL = "34020000001320000002";
    private static final String SERVER = "34020000002000000001";
    private static final String REALM = "3402000000";
    private GbSipEngine engine;
    private Peer peer;
    private Gb28181Properties config;
    private String deviceCharset = "UTF-8";
    private final BlockingQueue<VideoGatewayEvent> events = new LinkedBlockingQueue<>();
    private final List<VideoGatewayEvent> collected = new CopyOnWriteArrayList<>();
    private final AtomicInteger authCalls = new AtomicInteger();
    /** 网关重启恢复用的注册快照；默认空，恢复用例单独填充。 */
    private final List<VideoDeviceCredentials> restored = new CopyOnWriteArrayList<>();
    /** 级联事件：本测试只验证设备侧链路，收下即可，避免网关因缺实现无法装配。 */
    private final List<VideoPlatformEvent> platformEvents = new CopyOnWriteArrayList<>();
    private final AtomicInteger seq = new AtomicInteger();
    /**
     * 启动一个只监听本机的信令引擎。
     *
     * <p>先探一个空闲端口再绑定，两步之间端口可能被别的进程抢走（UDP 与 TCP 都要绑同一个号），
     * 所以绑不上就换一个端口重试，避免用例因为端口竞争偶发失败。
     */
    private void start(String transport) throws Exception {
        for (int attempt = 1; ; attempt++) {
            try { startOnce(transport); return; }
            catch (javax.sip.InvalidArgumentException ex) {
                if (attempt >= 5 || !(ex.getCause() instanceof java.io.IOException)) throw ex;
                if (engine != null) { engine.close(); engine = null; }
            }
        }
    }
    private void startOnce(String transport) throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) { port = free.getLocalPort(); }
        config = new Gb28181Properties().setPort(port).setServerId(SERVER).setRealm(REALM).setGatewayId("local-test")
                .setCommandTimeoutSeconds(3).setNonceSeconds(1);
        engine = new GbSipEngine(config, new VideoSipBackend() {
            @Override public VideoDeviceCredentials authenticate(VideoSipAuthenticate input) {
                authCalls.incrementAndGet();
                if (!DEVICE.equals(input.getGbDeviceId()) || !digest(input, "test-device-secret").equals(input.getResponse())) return null;
                return new VideoDeviceCredentials().setRegistrationId(UUID.randomUUID().toString()).setTenantId(1L).setDeviceId(2L)
                        .setGbDeviceId(DEVICE).setCharset(deviceCharset).setExpires(3600).setHeartbeatCount(3).setHeartbeatInterval(60);
            }
            @Override public void event(VideoGatewayEvent event) { events.add(event); collected.add(event); }
            @Override public List<VideoDeviceCredentials> restoreRegistrations() { return restored; }
            @Override public VideoPlatformDigest platformDigest(VideoPlatformDigest request) { return request; }
            @Override public void platformEvent(VideoPlatformEvent event) { platformEvents.add(event); }
        });
        engine.start(); peer = new Peer(transport, port);
    }
    @AfterEach void stop() throws Exception { if (engine != null) engine.close(); if (peer != null) peer.close(); }
    private static String md5(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    private static String digest(VideoSipAuthenticate value, String password) {
        String a = md5(value.getUsername() + ":" + value.getRealm() + ":" + password);
        String b = md5(value.getMethod() + ":" + value.getUri());
        return md5(a + ":" + value.getNonce() + (value.getQop() == null ? "" : ":" + value.getNc() + ":" + value.getCnonce() + ":" + value.getQop()) + ":" + b);
    }
    private String request(String method, String id, String body, String extra) {
        int number = seq.incrementAndGet();
        return method + " sip:" + SERVER + "@127.0.0.1:" + config.getPort() + " SIP/2.0\r\nVia: SIP/2.0/" + peer.transport
                + " 127.0.0.1:" + peer.localPort() + ";branch=z9hG4bK" + UUID.randomUUID() + ";rport\r\nFrom: <sip:" + id + "@" + REALM
                + ">;tag=devtag\r\nTo: <sip:" + SERVER + "@" + REALM + ">\r\nCall-ID: " + UUID.randomUUID() + "\r\nCSeq: " + number + " " + method
                + "\r\nMax-Forwards: 70\r\nContact: <sip:" + id + "@127.0.0.1:" + peer.localPort() + ";transport=" + peer.transport.toLowerCase(Locale.ROOT)
                + ">\r\nExpires: 3600\r\n" + extra + (body.isEmpty() ? "" : "Content-Type: Application/MANSCDP+xml\r\n")
                + "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + body;
    }
    private static String header(String message, String name) {
        Matcher match = Pattern.compile("(?im)^" + Pattern.quote(name) + ":\\s*(.+)\\r?$").matcher(message);
        assertTrue(match.find(), "缺少头 " + name); return match.group(1).trim();
    }
    private static String field(String text, String pattern) {
        Matcher match = Pattern.compile(pattern).matcher(text); assertTrue(match.find()); return match.group(1);
    }
    private String authorization(String nonce, String id) {
        String uri = "sip:" + SERVER + "@127.0.0.1:" + config.getPort();
        VideoSipAuthenticate digest = new VideoSipAuthenticate().setUsername(id).setRealm(REALM).setNonce(nonce).setUri(uri)
                .setMethod("REGISTER").setQop("auth").setNc("00000001").setCnonce("client-nonce");
        return "Authorization: Digest username=\"" + id + "\", realm=\"" + REALM + "\", nonce=\"" + nonce + "\", uri=\"" + uri
                + "\", response=\"" + digest(digest, "test-device-secret") + "\", algorithm=MD5, qop=auth, nc=00000001, cnonce=\"client-nonce\"\r\n";
    }
    private String register() throws Exception {
        peer.send(request("REGISTER", DEVICE, "", "")); String first = peer.receive(); assertTrue(first.startsWith("SIP/2.0 401"), first);
        String auth = authorization(field(first, "nonce=\"([^\"]+)\""), DEVICE);
        peer.send(request("REGISTER", DEVICE, "", auth)); assertTrue(peer.receive().startsWith("SIP/2.0 200"));
        await(VideoGatewayEvent.Type.REGISTERED); return auth;
    }
    private VideoGatewayEvent await(VideoGatewayEvent.Type type) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            VideoGatewayEvent event = events.poll(200, TimeUnit.MILLISECONDS);
            if (event != null && event.getType() == type) return event;
        }
        fail("未收到事件 " + type); return null;
    }
    private VideoSipCommand command(VideoSipCommand.Type type) {
        return new VideoSipCommand().setType(type).setRequestId(UUID.randomUUID().toString()).setGatewayId("local-test")
                .setTenantId(1L).setDeviceId(2L).setGbDeviceId(DEVICE).setChannelGbId(CHANNEL);
    }
    @ParameterizedTest @ValueSource(strings = {"UDP", "TCP"}) @Timeout(20)
    void presetQueryTargetsRegisteredDeviceAndKeepsChannelInXml(String transport) throws Exception {
        start(transport); register();
        engine.command(command(VideoSipCommand.Type.PRESET_QUERY));
        String query = peer.receive();
        assertTrue(query.startsWith("MESSAGE sip:" + DEVICE + "@"));
        assertTrue(header(query, "To").contains("sip:" + DEVICE + "@"));
        assertTrue(query.contains("<DeviceID>" + CHANNEL + "</DeviceID>"));
        String sn = field(query, "<SN>([0-9]+)</SN>");
        peer.send(response(query, ""));
        String presets = "<Response><CmdType>PresetQuery</CmdType><SN>" + sn + "</SN><DeviceID>" + CHANNEL
                + "</DeviceID><SumNum>1</SumNum><PresetList Num=\"1\"><Item><PresetID>1</PresetID>"
                + "<PresetName>门口</PresetName></Item></PresetList></Response>";
        peer.send(request("MESSAGE", DEVICE, presets, ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 200"));
        var result = await(VideoGatewayEvent.Type.PRESET_LIST);
        assertEquals("1", result.getItems().getFirst().get("PresetID"));
        assertEquals("门口", result.getItems().getFirst().get("PresetName"));
    }
    @ParameterizedTest @ValueSource(strings = {"UDP", "TCP"}) @Timeout(20)
    void tpseeEmptyPresetResponseCompletesQueryWithoutInventingPositions(String transport) throws Exception {
        start(transport); register();
        engine.command(command(VideoSipCommand.Type.PRESET_QUERY));
        String query = peer.receive();
        String sn = field(query, "<SN>([0-9]+)</SN>");
        peer.send(response(query, ""));
        String empty = "<?xml version=\"1.0\" encoding=\"GB2312\"?>\n<Response>\n<CmdType>PresetQuery</CmdType>\n<SN>"
                + sn + "</SN>\n<DeviceID>" + CHANNEL + "</DeviceID>\n<SumNum>0</SumNum>\n</PresetList>\n</Response>\n";
        peer.send(request("MESSAGE", DEVICE, empty, ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 200"));
        var result = await(VideoGatewayEvent.Type.PRESET_LIST);
        assertEquals(0, GbXmlCodec.parse(empty.getBytes(StandardCharsets.UTF_8), 4096).total());
        assertTrue(result.getItems().isEmpty());
        assertThrows(Exception.class, () -> GbXmlCodec.parse(empty.replace("<SumNum>0", "<SumNum>1").getBytes(StandardCharsets.UTF_8), 4096));
        assertThrows(Exception.class, () -> GbXmlCodec.parse(empty.replace("<CmdType>PresetQuery", "<CmdType>Catalog").getBytes(StandardCharsets.UTF_8), 4096));
    }
    private String response(String request, String body) {
        return "SIP/2.0 200 OK\r\nVia: " + header(request, "Via") + "\r\nFrom: " + header(request, "From")
                + "\r\nTo: " + header(request, "To") + (header(request, "To").contains("tag=") ? "" : ";tag=device-response")
                + "\r\nCall-ID: " + header(request, "Call-ID") + "\r\nCSeq: " + header(request, "CSeq")
                + "\r\nContact: <sip:" + DEVICE + "@127.0.0.1:" + peer.localPort() + ";transport=" + peer.transport.toLowerCase(Locale.ROOT)
                + ">\r\n" + (body.isEmpty() ? "" : "Content-Type: application/sdp\r\n")
                + "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + body;
    }
    @ParameterizedTest @ValueSource(strings = {"UDP", "TCP"}) @Timeout(30)
    void registrationHeartbeatInviteAckByeAndPtzUseActualTransport(String transport) throws Exception {
        start(transport); String auth = register();
        // 原样重放：只换来一次新质询，既不成功也不触达业务端鉴权
        int calls = authCalls.get();
        peer.send(request("REGISTER", DEVICE, "", auth)); assertTrue(peer.receive().startsWith("SIP/2.0 401"));
        assertEquals(calls, authCalls.get());
        String heartbeat = "<Notify><CmdType>Keepalive</CmdType><SN>1</SN><DeviceID>" + DEVICE + "</DeviceID><Status>OK</Status></Notify>";
        peer.send(request("MESSAGE", DEVICE, heartbeat, "")); assertTrue(peer.receive().startsWith("SIP/2.0 200")); await(VideoGatewayEvent.Type.HEARTBEAT);
        VideoSipCommand invite = command(VideoSipCommand.Type.INVITE).setSessionId("session1").setStreamMode("TCP-ACTIVE").setStreamIdentification("streamnumber:1")
                .setRtpHost("127.0.0.1").setRtpPort(30000).setSsrc("0100000001");
        engine.command(invite); String outbound = peer.receive(); assertTrue(outbound.startsWith("INVITE ")); assertTrue(outbound.contains("a=setup:active")); assertTrue(outbound.contains("a=streamnumber:1\r\n"));
        peer.send(response(outbound, "v=0\r\nc=IN IP4 127.0.0.1\r\nm=video 30002 TCP/RTP/AVP 96\r\na=setup:passive\r\n"));
        assertTrue(peer.receive().startsWith("ACK ")); VideoGatewayEvent accepted = await(VideoGatewayEvent.Type.SIP_ACCEPTED);
        assertEquals(30002, accepted.getRtpPort()); assertEquals("127.0.0.1", accepted.getRtpHost());
        engine.command(command(VideoSipCommand.Type.BYE).setSessionId("session1")); String bye = peer.receive(); assertTrue(bye.startsWith("BYE "));
        peer.send(response(bye, "")); await(VideoGatewayEvent.Type.SESSION_ENDED);
        engine.command(command(VideoSipCommand.Type.PTZ).setPtzCommand("A50F0101010000B7")); String move = peer.receive(); assertTrue(move.contains("A50F0101010000B7")); peer.send(response(move, ""));
        String stop = peer.receive(); assertTrue(stop.contains("A50F0100000000B5"), "必须自动发停止"); peer.send(response(stop, ""));
    }
    @Test @Timeout(20)
    void udpInviteAnswerWithPrivateContactKeepsAuthenticatedPeerForAckAndBye() throws Exception {
        start("UDP"); register();
        engine.command(command(VideoSipCommand.Type.INVITE).setSessionId("nat-session")
                .setStreamMode("TCP-PASSIVE").setRtpHost("127.0.0.1").setRtpPort(30000).setSsrc("0100000001"));
        String invite = peer.receive();
        String answer = response(invite, "v=0\r\nc=IN IP4 127.0.0.2\r\nm=video 30002 TCP/RTP/AVP 96\r\na=setup:active\r\n")
                .replace(";rport\r\n", ";rport=" + config.getPort() + "\r\n")
                .replace("@127.0.0.1:" + peer.localPort() + ";transport=udp", "@127.0.0.2:5060;transport=udp");
        peer.send(answer);
        String ack = peer.receive();
        assertTrue(ack.startsWith("ACK "), ack);
        assertTrue(ack.startsWith("ACK sip:" + DEVICE + "@127.0.0.1:" + peer.localPort()), ack);
        await(VideoGatewayEvent.Type.SIP_ACCEPTED);
        engine.command(command(VideoSipCommand.Type.PLAYBACK_CONTROL).setSessionId("nat-session").setPlaybackAction("PAUSE"));
        String info = peer.receive();
        assertTrue(info.startsWith("INFO sip:" + DEVICE + "@127.0.0.1:" + peer.localPort()), info);
        peer.send(response(info, ""));
        engine.command(command(VideoSipCommand.Type.BYE).setSessionId("nat-session"));
        String bye = peer.receive();
        assertTrue(bye.startsWith("BYE sip:" + DEVICE + "@127.0.0.1:" + peer.localPort()), bye);
        peer.send(response(bye, ""));
        await(VideoGatewayEvent.Type.SESSION_ENDED);
    }

    @ParameterizedTest @ValueSource(strings = {"UDP", "TCP"}) @Timeout(20)
    void catalogWithoutEncodingDeclarationUsesRegisteredDeviceCharset(String transport) throws Exception {
        deviceCharset = "GB2312";
        start(transport); register();
        engine.command(command(VideoSipCommand.Type.CATALOG));
        String query = peer.receive();
        String sn = field(query, "<SN>([0-9]+)</SN>");
        peer.send(response(query, ""));
        String body = "<?xml version=\"1.0\"?><Response><CmdType>Catalog</CmdType><SN>" + sn
                + "</SN><DeviceID>" + DEVICE + "</DeviceID><SumNum>1</SumNum><DeviceList Num=\"1\"><Item><DeviceID>"
                + CHANNEL + "</DeviceID><Name>仓内东_2云台</Name><Status>ON</Status></Item></DeviceList></Response>";
        Charset charset = Charset.forName(deviceCharset);
        String packet = request("MESSAGE", DEVICE, body, "")
                .replace("Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length,
                        "Content-Length: " + body.getBytes(charset).length);
        peer.send(packet.getBytes(charset));
        assertTrue(peer.receive().startsWith("SIP/2.0 200"));
        assertEquals("仓内东_2云台", await(VideoGatewayEvent.Type.CATALOG).getItems().getFirst().get("Name"));
    }

    @Test
    void explicitXmlEncodingAndUnicodeSignatureOverrideDeviceFallback() throws Exception {
        String body = "<Response><CmdType>Catalog</CmdType><SN>1</SN><DeviceID>" + DEVICE
                + "</DeviceID><SumNum>1</SumNum><DeviceList><Item><DeviceID>" + CHANNEL
                + "</DeviceID><Name>东南墙角</Name></Item></DeviceList></Response>";
        byte[] declared = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + body).getBytes(StandardCharsets.UTF_8);
        assertEquals("东南墙角", GbXmlCodec.parse(declared, 4096, "GB2312").items().getFirst().get("Name"));
        byte[] unicode = body.getBytes(StandardCharsets.UTF_16);
        assertEquals("东南墙角", GbXmlCodec.parse(unicode, 4096, "GB2312").items().getFirst().get("Name"));
        String evil = "<!DOCTYPE x [<!ENTITY a SYSTEM 'file:///nonexistent'>]><Notify><CmdType>Keepalive</CmdType><SN>1</SN><DeviceID>"
                + DEVICE + "</DeviceID><Status>&a;</Status></Notify>";
        assertThrows(Exception.class, () -> GbXmlCodec.parse(evil.getBytes(Charset.forName("GB2312")), 4096, "GB2312"));
    }

    @ParameterizedTest @ValueSource(strings = {"UDP", "TCP"}) @Timeout(25)
    void catalogAndRecordQueryCorrelateDeviceAndSnAndRejectXmlEntities(String transport) throws Exception {
        start(transport);
        peer.send(request("MESSAGE", DEVICE, "<Notify><CmdType>Keepalive</CmdType><SN>1</SN><DeviceID>" + DEVICE + "</DeviceID></Notify>", ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 403")); register();
        engine.command(command(VideoSipCommand.Type.CATALOG)); String query = peer.receive(); String sn = field(query, "<SN>([0-9]+)</SN>"); peer.send(response(query, ""));
        String catalog = "<Response><CmdType>Catalog</CmdType><SN>" + sn + "</SN><DeviceID>" + DEVICE + "</DeviceID><SumNum>1</SumNum><DeviceList Num=\"1\"><Item><DeviceID>" + CHANNEL + "</DeviceID><Name>摄像头</Name><Status>ON</Status></Item></DeviceList></Response>";
        peer.send(request("MESSAGE", DEVICE, catalog, "")); assertTrue(peer.receive().startsWith("SIP/2.0 200")); assertEquals(1, await(VideoGatewayEvent.Type.CATALOG).getItems().size());
        peer.send(request("MESSAGE", DEVICE, catalog, "")); assertTrue(peer.receive().startsWith("SIP/2.0 200"));
        assertEquals(1, collected.stream().filter(event -> event.getType() == VideoGatewayEvent.Type.CATALOG).count());
        engine.command(command(VideoSipCommand.Type.RECORD_QUERY).setStartTime("2026-09-18T00:00:00").setEndTime("2026-09-18T23:59:59"));
        query = peer.receive(); assertTrue(query.contains("<StartTime>2026-09-18T00:00:00</StartTime>"));
        sn = field(query, "<SN>([0-9]+)</SN>"); peer.send(response(query, ""));
        String record = "<Response><CmdType>RecordInfo</CmdType><SN>" + sn + "</SN><DeviceID>" + CHANNEL + "</DeviceID><SumNum>1</SumNum><RecordList Num=\"1\"><Item><DeviceID>" + CHANNEL + "</DeviceID><StartTime>2026-09-18T01:00:00</StartTime><EndTime>2026-09-18T02:00:00</EndTime></Item></RecordList></Response>";
        peer.send(request("MESSAGE", DEVICE, record, "")); assertTrue(peer.receive().startsWith("SIP/2.0 200")); assertEquals(1, await(VideoGatewayEvent.Type.RECORD_INFO).getTotal());
        String evil = "<!DOCTYPE x [<!ENTITY a SYSTEM 'file:///nonexistent'>]><Notify><CmdType>Keepalive</CmdType><SN>1</SN><DeviceID>" + DEVICE + "</DeviceID><Status>&a;</Status></Notify>";
        peer.send(request("MESSAGE", DEVICE, evil, "")); assertFalse(peer.receive().startsWith("SIP/2.0 200"));
    }
    /**
     * 注册成功应答必须带国标格式的 Date，注销复用旧随机数时要重新质询而不是拒绝。
     *
     * <p>dev 实机海康 DS-2CD1245-LA 复现：应答缺 Date 时设备判注册失败，立即用上一轮随机数发注销，
     * 网关回 403 后设备每分钟重试一轮，平台侧显示在线、设备侧始终不在线。
     */
    @ParameterizedTest @ValueSource(strings = {"UDP", "TCP"}) @Timeout(20)
    void registerOkCarriesGbDateAndReusedNonceIsRechallenged(String transport) throws Exception {
        start(transport);
        peer.send(request("REGISTER", DEVICE, "", "")); String first = peer.receive();
        String auth = authorization(field(first, "nonce=\"([^\"]+)\""), DEVICE);
        peer.send(request("REGISTER", DEVICE, "", auth)); String ok = peer.receive();
        assertTrue(ok.startsWith("SIP/2.0 200"), ok);
        assertTrue(header(ok, "Date").matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}"), ok);
        await(VideoGatewayEvent.Type.REGISTERED);
        peer.send(request("REGISTER", DEVICE, "", auth).replace("Expires: 3600", "Expires: 0")); String again = peer.receive();
        assertTrue(again.startsWith("SIP/2.0 401"), again);
        String fresh = authorization(field(again, "nonce=\"([^\"]+)\""), DEVICE);
        peer.send(request("REGISTER", DEVICE, "", fresh).replace("Expires: 3600", "Expires: 0")); String bye = peer.receive();
        assertTrue(bye.startsWith("SIP/2.0 200"), bye);
        await(VideoGatewayEvent.Type.UNREGISTERED);
    }
    /** 挂断一个网关已不认识的会话：直接回报已结束，不能抛错（抛错会让命令不被确认、被框架无限重发）。 */
    @Test @Timeout(20) void byeForUnknownSessionReportsEndedInsteadOfFailing() throws Exception {
        start("UDP"); register();
        assertDoesNotThrow(() -> engine.command(command(VideoSipCommand.Type.BYE).setSessionId("ghost-session")));
        VideoGatewayEvent ended = await(VideoGatewayEvent.Type.SESSION_ENDED);
        assertEquals("ghost-session", ended.getSessionId());
    }
    @Test @Timeout(20) void unknownDeviceAndForeignSourceAreRejected() throws Exception {
        start("UDP"); register();
        try (Peer foreign = new Peer("UDP", config.getPort())) {
            foreign.send(request("MESSAGE", DEVICE, "<Notify><CmdType>Keepalive</CmdType><SN>1</SN><DeviceID>" + DEVICE + "</DeviceID></Notify>", ""));
            String refused = foreign.receive(); assertTrue(refused.startsWith("SIP/2.0 403"), refused);
        }
        peer.send(request("REGISTER", CHANNEL, "", "")); String challenge = peer.receive();
        peer.send(request("REGISTER", CHANNEL, "", authorization(field(challenge, "nonce=\"([^\"]+)\""), CHANNEL)));
        assertTrue(peer.receive().startsWith("SIP/2.0 403"));
    }
    @Test @Timeout(20) void nonceExpirationDoesNotAuthenticateAndTransportCannotBeSpoofed() throws Exception {
        start("UDP"); peer.send(request("REGISTER", DEVICE, "", "")); String challenge = peer.receive();
        String auth = authorization(field(challenge, "nonce=\"([^\"]+)\""), DEVICE);
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        try { CountDownLatch expired = new CountDownLatch(1); timer.schedule(expired::countDown, 1200, TimeUnit.MILLISECONDS); assertTrue(expired.await(2, TimeUnit.SECONDS)); }
        finally { timer.shutdownNow(); }
        peer.send(request("REGISTER", DEVICE, "", auth)); assertTrue(peer.receive().startsWith("SIP/2.0 401")); assertEquals(0, authCalls.get());
        String spoofed = request("REGISTER", DEVICE, "", "").replace("Via: SIP/2.0/UDP", "Via: SIP/2.0/TCP");
        peer.udp.setSoTimeout(500); peer.send(spoofed);
        try { assertFalse(peer.receive().startsWith("SIP/2.0 200")); }
        catch (SocketTimeoutException rejectedByStack) { /* 协议栈可直接丢弃传输不一致的畸形报文。 */ }
        finally { peer.udp.setSoTimeout(6000); }
        assertEquals(0, authCalls.get()); register(); assertEquals(1, authCalls.get());
    }
    @Test @Timeout(20) void repeatedStopWaitsForProvisionalResponseAndCreatesOneCancel() throws Exception {
        start("TCP"); register();
        String session = "stop-while-starting";
        engine.command(command(VideoSipCommand.Type.INVITE).setSessionId(session).setStreamMode("UDP")
                .setRtpHost("127.0.0.1").setRtpPort(30000).setSsrc("0100000002"));
        String invite = peer.receive();
        engine.command(command(VideoSipCommand.Type.BYE).setSessionId(session));
        engine.command(command(VideoSipCommand.Type.BYE).setSessionId(session));
        peer.send(response(invite, "").replace("SIP/2.0 200 OK", "SIP/2.0 180 Ringing"));
        String cancel = peer.receive();
        assertTrue(cancel.startsWith("CANCEL "));
        // 取消事务已建立，再次停止仍应被正常受理。
        engine.command(command(VideoSipCommand.Type.BYE).setSessionId(session));
        peer.send(response(cancel, ""));
        peer.send(response(invite, "").replace("SIP/2.0 200 OK", "SIP/2.0 487 Request Terminated"));
        assertTrue(peer.receive().startsWith("ACK "));
        await(VideoGatewayEvent.Type.SESSION_ENDED);
    }

    @Test @Timeout(25) void timedOutInviteStillAcknowledgesAndTerminatesLateSuccess() throws Exception {
        start("UDP"); register();
        VideoSipCommand invite = command(VideoSipCommand.Type.INVITE).setSessionId("late-session").setStreamMode("UDP")
                .setRtpHost("127.0.0.1").setRtpPort(30000).setSsrc("0100000002");
        engine.command(invite); String initial = peer.receive(); assertTrue(initial.startsWith("INVITE "));
        // 先返回 180 使事务处于 proceeding；之后等待业务超时，模拟跨网迟到 200。
        peer.send(response(initial, "").replace("SIP/2.0 200 OK", "SIP/2.0 180 Ringing"));
        await(VideoGatewayEvent.Type.SIP_FAILED);
        peer.send(response(initial, "v=0\r\nc=IN IP4 127.0.0.1\r\nm=video 30002 RTP/AVP 96\r\n"));
        boolean ack = false, bye = false;
        for (int i = 0; i < 8 && !(ack && bye); i++) {
            String value = peer.receive();
            if (value.startsWith("ACK ")) ack = true;
            if (value.startsWith("BYE ")) { bye = true; peer.send(response(value, "")); }
            if (value.startsWith("CANCEL ")) peer.send(response(value, ""));
        }
        assertTrue(ack, "迟到 200 必须 ACK"); assertTrue(bye, "已超时会话必须 BYE");
        await(VideoGatewayEvent.Type.SESSION_ENDED);
        assertEquals(0, collected.stream().filter(event -> event.getType() == VideoGatewayEvent.Type.SIP_ACCEPTED).count());
    }
    @Test @Timeout(20) void playbackBuildsTimedSdpAndShutdownTerminatesDialog() throws Exception {
        start("TCP"); register();
        VideoSipCommand playback = command(VideoSipCommand.Type.PLAYBACK).setSessionId("playback-session").setStreamMode("TCP-PASSIVE")
                .setRtpHost("127.0.0.1").setRtpPort(30000).setSsrc("1100000002").setStartTime("2026-09-18T01:00:00").setEndTime("2026-09-18T02:00:00");
        engine.command(playback); String invite = peer.receive();
        assertTrue(invite.contains("s=Playback")); assertTrue(invite.contains("a=setup:passive")); assertFalse(invite.contains("t=0 0"));
        peer.send(response(invite, "v=0\r\nc=IN IP4 127.0.0.1\r\nm=video 30002 TCP/RTP/AVP 96\r\na=setup:active\r\n"));
        assertTrue(peer.receive().startsWith("ACK ")); await(VideoGatewayEvent.Type.SIP_ACCEPTED);
        engine.close(); assertTrue(peer.receive().startsWith("BYE ")); await(VideoGatewayEvent.Type.OFFLINE);
        assertThrows(IllegalArgumentException.class, () -> engine.command(command(VideoSipCommand.Type.CATALOG)));
    }
    @Test @Timeout(20) void addressChangeIsRejectedUnlessExplicitlyAllowed() throws Exception {
        start("UDP"); register();
        try (Peer moved = new Peer("UDP", config.getPort())) {
            String keepalive = "<Notify><CmdType>Keepalive</CmdType><SN>1</SN><DeviceID>" + DEVICE + "</DeviceID><Status>OK</Status></Notify>";
            moved.send(request("MESSAGE", DEVICE, keepalive, ""));
            assertTrue(moved.receive().startsWith("SIP/2.0 403"), "默认不接受换源心跳");
            config.setAllowAddressChange(true);
            moved.send(request("MESSAGE", DEVICE, keepalive, ""));
            assertTrue(moved.receive().startsWith("SIP/2.0 200"), "显式允许后按新来源继续心跳");
            VideoGatewayEvent event = await(VideoGatewayEvent.Type.HEARTBEAT);
            assertEquals(moved.localPort(), event.getRemotePort(), "事件必须带出新的来源端口，服务端据此更新档案");
        }
    }

    @Test @Timeout(20) void restoredRegistrationAcceptsKeepaliveWithoutReRegistration() throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) { port = free.getLocalPort(); }
        config = new Gb28181Properties().setPort(port).setServerId(SERVER).setRealm(REALM).setGatewayId("local-test")
                .setCommandTimeoutSeconds(3).setNonceSeconds(1);
        peer = new Peer("UDP", port);
        restored.add(new VideoDeviceCredentials().setRegistrationId("restored-registration").setTenantId(1L).setDeviceId(2L)
                .setGbDeviceId(DEVICE).setCharset("UTF-8").setExpires(3600).setHeartbeatCount(3).setHeartbeatInterval(60)
                .setTransport("UDP").setRemoteHost("127.0.0.1").setRemotePort(peer.localPort())
                .setExpiresAt(System.currentTimeMillis() + 600000));
        engine = new GbSipEngine(config, new VideoSipBackend() {
            @Override public VideoDeviceCredentials authenticate(VideoSipAuthenticate input) { authCalls.incrementAndGet(); return null; }
            @Override public void event(VideoGatewayEvent event) { events.add(event); collected.add(event); }
            @Override public List<VideoDeviceCredentials> restoreRegistrations() { return restored; }
            @Override public VideoPlatformDigest platformDigest(VideoPlatformDigest request) { return request; }
            @Override public void platformEvent(VideoPlatformEvent event) { platformEvents.add(event); }
        });
        engine.start();
        String keepalive = "<Notify><CmdType>Keepalive</CmdType><SN>1</SN><DeviceID>" + DEVICE + "</DeviceID><Status>OK</Status></Notify>";
        peer.send(request("MESSAGE", DEVICE, keepalive, ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 200"), "恢复的登记必须能继续接受心跳");
        assertEquals("restored-registration", await(VideoGatewayEvent.Type.HEARTBEAT).getRegistrationId());
        assertEquals(0, authCalls.get(), "恢复过程不重新走设备鉴权");
    }

    @Test @Timeout(25) void catalogAcceptsGroupNodesAndKeepsNestedPtzType() throws Exception {
        start("UDP"); register();
        engine.command(command(VideoSipCommand.Type.CATALOG));
        String query = peer.receive(); String sn = field(query, "<SN>([0-9]+)</SN>"); peer.send(response(query, ""));
        String group = "34020000002150000001";
        String catalog = "<Response><CmdType>Catalog</CmdType><SN>" + sn + "</SN><DeviceID>" + DEVICE + "</DeviceID><SumNum>3</SumNum>"
                + "<DeviceList Num=\"3\">"
                + "<Item><DeviceID>3402000000</DeviceID><Name>行政区划</Name></Item>"
                + "<Item><DeviceID>" + group + "</DeviceID><Name>业务分组</Name><Parental>1</Parental></Item>"
                + "<Item><DeviceID>" + CHANNEL + "</DeviceID><Name>通道</Name><Status>ON</Status><Info><PTZType>1</PTZType></Info></Item>"
                + "</DeviceList></Response>";
        peer.send(request("MESSAGE", DEVICE, catalog, ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 200"), "含行政区划与分组节点的目录不能整片被拒");
        VideoGatewayEvent event = await(VideoGatewayEvent.Type.CATALOG);
        assertEquals(3, event.getItems().size());
        assertEquals("3402000000", event.getItems().get(0).get("DeviceID"));
        assertEquals("1", event.getItems().get(2).get("PTZType"), "嵌套 Info 下的云台类型不能丢");
    }

    @Test @Timeout(20) void subscribeCarriesEventHeaderAndReportsExpires() throws Exception {
        start("UDP"); register();
        engine.command(command(VideoSipCommand.Type.SUBSCRIBE_CATALOG).setExpires(600));
        String subscribe = peer.receive();
        assertTrue(subscribe.startsWith("SUBSCRIBE "), subscribe);
        assertTrue(subscribe.contains("Event: Catalog"), subscribe);
        assertTrue(subscribe.contains("Expires: 600"), subscribe);
        peer.send(response(subscribe, "").replace("Content-Length: 0", "Expires: 600\r\nContent-Length: 0"));
        VideoGatewayEvent result = await(VideoGatewayEvent.Type.SUBSCRIBE_RESULT);
        assertEquals(600, result.getExpires());
    }

    /**
     * 历史报警查询：设备按 SN 分片回 AlarmList，必须能关联上并产出 ALARM_LIST。
     *
     * <p>此前 ALARM_QUERY 不在 SN 关联名单里，应答找不到登记被回 403，且解析器不认 AlarmList，任务永远完不成。
     */
    @Test @Timeout(20) void alarmQueryResponseIsCorrelatedAndParsed() throws Exception {
        start("UDP"); register();
        engine.command(command(VideoSipCommand.Type.ALARM_QUERY).setStartTime("2026-09-29T00:00:00").setEndTime("2026-09-29T23:59:59"));
        String query = peer.receive();
        assertTrue(query.contains("<CmdType>Alarm</CmdType>"), query);
        String sn = field(query, "<SN>([0-9]+)</SN>"); peer.send(response(query, ""));
        String alarms = "<Response><CmdType>Alarm</CmdType><SN>" + sn + "</SN><DeviceID>" + DEVICE + "</DeviceID><SumNum>1</SumNum>"
                + "<AlarmList Num=\"1\"><Item><DeviceID>" + CHANNEL + "</DeviceID><AlarmPriority>1</AlarmPriority><AlarmMethod>5</AlarmMethod>"
                + "<AlarmTime>2026-09-29T08:00:00</AlarmTime><AlarmType>2</AlarmType><AlarmDescription>移动侦测</AlarmDescription></Item></AlarmList></Response>";
        peer.send(request("MESSAGE", DEVICE, alarms, ""));
        String reply = peer.receive(); assertTrue(reply.startsWith("SIP/2.0 200"), reply);
        VideoGatewayEvent event = await(VideoGatewayEvent.Type.ALARM_LIST);
        assertEquals(1, event.getItems().size());
        assertEquals("移动侦测", event.getItems().get(0).get("AlarmDescription"));
    }
    /** 设备配置下发：设备回 Response/DeviceConfig 表示是否接受，要按 SN 关联出结果（此前被回 403）。 */
    @Test @Timeout(20) void deviceConfigResponseIsCorrelatedBySn() throws Exception {
        start("UDP"); register();
        engine.command(command(VideoSipCommand.Type.DEVICE_CONFIG).setParams(Map.of("name", "机柜")));
        String query = peer.receive();
        assertTrue(query.contains("<CmdType>DeviceConfig</CmdType>"), query);
        String sn = field(query, "<SN>([0-9]+)</SN>"); peer.send(response(query, ""));
        String result = "<Response><CmdType>DeviceConfig</CmdType><SN>" + sn + "</SN><DeviceID>" + DEVICE + "</DeviceID><Result>OK</Result></Response>";
        peer.send(request("MESSAGE", DEVICE, result, ""));
        String reply = peer.receive(); assertTrue(reply.startsWith("SIP/2.0 200"), reply);
        assertEquals("OK", await(VideoGatewayEvent.Type.CONTROL_RESULT).getPayload().get("Result"));
    }
    @Test @Timeout(20) void deviceInfoResponseIsCorrelatedBySn() throws Exception {
        start("UDP"); register();
        engine.command(command(VideoSipCommand.Type.DEVICE_INFO));
        String query = peer.receive();
        assertTrue(query.contains("<CmdType>DeviceInfo</CmdType>"), query);
        String sn = field(query, "<SN>([0-9]+)</SN>"); peer.send(response(query, ""));
        String info = "<Response><CmdType>DeviceInfo</CmdType><SN>" + sn + "</SN><DeviceID>" + DEVICE
                + "</DeviceID><DeviceName>前端设备</DeviceName><Manufacturer>厂商</Manufacturer><Model>型号</Model><Firmware>V1.0</Firmware><Result>OK</Result></Response>";
        peer.send(request("MESSAGE", DEVICE, info, ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 200"));
        VideoGatewayEvent event = await(VideoGatewayEvent.Type.DEVICE_INFO);
        assertEquals("厂商", event.getPayload().get("Manufacturer"));
        assertEquals("V1.0", event.getPayload().get("Firmware"));
    }

    @Test @Timeout(20) void alarmAndPositionNotifyAreForwardedWithPayload() throws Exception {
        start("UDP"); register();
        String alarm = "<Notify><CmdType>Alarm</CmdType><SN>2</SN><DeviceID>" + CHANNEL + "</DeviceID><AlarmPriority>1</AlarmPriority>"
                + "<AlarmMethod>5</AlarmMethod><AlarmTime>2026-09-20T10:00:00</AlarmTime><AlarmDescription>越界</AlarmDescription></Notify>";
        peer.send(request("MESSAGE", DEVICE, alarm, ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 200"));
        VideoGatewayEvent alarmEvent = await(VideoGatewayEvent.Type.ALARM);
        assertEquals("1", alarmEvent.getPayload().get("AlarmPriority"));
        assertEquals(CHANNEL, alarmEvent.getChannelGbId(), "通道级告警要带出通道编码");
        String position = "<Notify><CmdType>MobilePosition</CmdType><SN>3</SN><DeviceID>" + CHANNEL + "</DeviceID>"
                + "<Time>2026-09-20T10:00:01</Time><Longitude>116.30</Longitude><Latitude>39.98</Latitude><Speed>12.5</Speed></Notify>";
        peer.send(request("MESSAGE", DEVICE, position, ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 200"));
        assertEquals("116.30", await(VideoGatewayEvent.Type.MOBILE_POSITION).getPayload().get("Longitude"));
    }

    @ParameterizedTest @ValueSource(strings = {"UDP", "TCP"}) @Timeout(20)
    void positionQueryResponseRequiresMatchingSnAndChannel(String transport) throws Exception {
        start(transport); register();
        var command = command(VideoSipCommand.Type.POSITION_QUERY);
        engine.command(command);
        String query = peer.receive();
        String sn = field(query, "<SN>([0-9]+)</SN>");
        peer.send(response(query, ""));
        peer.send(request("MESSAGE", DEVICE, "<Response><CmdType>DeviceInfo</CmdType><SN>"
                + sn + "</SN><DeviceID>" + DEVICE + "</DeviceID><Result>OK</Result></Response>", ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 403"));
        String fields = "<Longitude>116.30</Longitude><Latitude>39.98</Latitude>";
        String prefix = "<Response><CmdType>MobilePosition</CmdType><SN>" + sn + "</SN><DeviceID>";
        peer.send(request("MESSAGE", DEVICE, prefix + DEVICE + "</DeviceID>" + fields + "</Response>", ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 403"));
        String valid = prefix + CHANNEL + "</DeviceID>" + fields + "</Response>";
        peer.send(request("MESSAGE", DEVICE, valid, ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 200"));
        var event = await(VideoGatewayEvent.Type.MOBILE_POSITION);
        assertEquals(command.getRequestId(), event.getRequestId());
        assertEquals(CHANNEL, event.getChannelGbId());
        peer.send(request("MESSAGE", DEVICE, valid, ""));
        assertTrue(peer.receive().startsWith("SIP/2.0 403"));
    }

    /** TCP 严格按 Content-Length 分帧，测试客户端不替代被测成熟 SIP 协议栈。 */
    private static final class Peer implements AutoCloseable {
        final String transport;
        final int serverPort;
        DatagramSocket udp;
        Socket tcp;
        InputStream input;
        Peer(String transport, int port) throws Exception {
            this.transport = transport; this.serverPort = port;
            if ("UDP".equals(transport)) { udp = new DatagramSocket(0, InetAddress.getLoopbackAddress()); udp.setSoTimeout(6000); }
            else { tcp = new Socket("127.0.0.1", port); tcp.setSoTimeout(6000); input = tcp.getInputStream(); }
        }
        int localPort() { return udp == null ? tcp.getLocalPort() : udp.getLocalPort(); }
        void send(String value) throws Exception {
            send(value.getBytes(StandardCharsets.UTF_8));
        }
        void send(byte[] data) throws Exception {
            if (udp != null) udp.send(new DatagramPacket(data, data.length, InetAddress.getLoopbackAddress(), serverPort));
            else { tcp.getOutputStream().write(data); tcp.getOutputStream().flush(); }
        }
        String receive() throws Exception {
            if (udp != null) { byte[] bytes = new byte[65536]; DatagramPacket packet = new DatagramPacket(bytes, bytes.length); udp.receive(packet); return new String(bytes, 0, packet.getLength(), StandardCharsets.UTF_8); }
            ByteArrayOutputStream header = new ByteArrayOutputStream(); int state = 0;
            while (state < 4) { int next = input.read(); if (next < 0) throw new EOFException(); header.write(next);
                state = next == (state % 2 == 0 ? '\r' : '\n') ? state + 1 : (next == '\r' ? 1 : 0); }
            String text = header.toString(StandardCharsets.UTF_8); int length = Integer.parseInt(header(text, "Content-Length"));
            return text + new String(input.readNBytes(length), StandardCharsets.UTF_8);
        }
        @Override public void close() throws Exception { if (udp != null) udp.close(); if (tcp != null) tcp.close(); }
    }
}
