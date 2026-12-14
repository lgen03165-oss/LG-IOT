package com.mlr.module.iot.gateway.protocol.gb28181;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import com.mlr.module.iot.core.video.*;
import gov.nist.javax.sip.RequestEventExt;
import gov.nist.javax.sip.ResponseEventExt;
import gov.nist.javax.sip.message.SIPMessage;
import lombok.extern.slf4j.Slf4j;
import javax.sip.*;
import javax.sip.address.*;
import javax.sip.header.*;
import javax.sip.message.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** 基于成熟 JAIN SIP 的 UDP/TCP 信令引擎；信令成功不代表媒体成功。 */
@Slf4j
public final class GbSipEngine implements SipListener, AutoCloseable {
    private final Gb28181Properties config;
    private final VideoSipBackend backend;
    private SipStack stack;
    // 三个工厂在 start() 中一次性赋值，之后由多个信令线程只读使用；volatile 保证其他线程看到已初始化的实例。
    private volatile AddressFactory addresses;
    private volatile HeaderFactory headers;
    private volatile MessageFactory messages;
    private final Map<String, SipProvider> providers = new ConcurrentHashMap<>();
    private final Map<String, Registration> registrations = new ConcurrentHashMap<>();
    private final Map<String, Challenge> challenges = new ConcurrentHashMap<>();
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final Map<String, Pending> queries = new ConcurrentHashMap<>();
    private final Map<SubscriptionKey, SubscriptionDialog> subscriptions = new ConcurrentHashMap<>();
    private final Map<String, ActiveDialog> dialogs = new ConcurrentHashMap<>();
    /** 设备反向发起、等待服务端应答的点播（语音广播）。 */
    private final Map<String, DeviceInvite> deviceInvites = new ConcurrentHashMap<>();
    private final Map<String, Long> acceptedCommands = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong(1);
    private ScheduledExecutorService scheduler;
    private GbPlatformClient platforms;
    private volatile boolean closed = true;
    private record Source(String host, int port, String transport) { }
    private static final class Registration {
        final VideoDeviceCredentials device;
        volatile Source source;
        final long expiresAt;
        volatile long lastSeen;
        final String registerCall;
        final long registerSequence;
        Registration(VideoDeviceCredentials device, Source source, long expiresAt, String call, long cseq) {
            this.device = device; this.source = source; this.expiresAt = expiresAt;
            this.registerCall = call; this.registerSequence = cseq; this.lastSeen = System.currentTimeMillis();
        }
    }
    private static final class Challenge {
        final String device;
        final Source source;
        final long expiresAt;
        boolean used;
        Challenge(String device, Source source, long expiresAt) { this.device = device; this.source = source; this.expiresAt = expiresAt; }
    }
    private static final class Pending {
        final VideoSipCommand command;
        final Registration registration;
        /** 等待期限；目录、录像等分片响应每收到一片就顺延，避免大目录被固定期限截断。 */
        volatile long deadline;
        /** 分片顺延的总上限，超过即结束等待。 */
        final long hardDeadline;
        final String sn;
        final Set<String> seen = new HashSet<>();
        ClientTransaction transaction;
        Integer total;
        volatile boolean cancelled;
        boolean provisionalReceived;
        boolean finalReceived;
        boolean cancelCreated;
        volatile long retireAt;
        Pending(VideoSipCommand command, Registration registration, long deadline, String sn) {
            this(command, registration, deadline, deadline, sn);
        }
        Pending(VideoSipCommand command, Registration registration, long deadline, long hardDeadline, String sn) {
            this.command = command; this.registration = registration; this.deadline = deadline;
            this.hardDeadline = hardDeadline; this.sn = sn;
        }
    }
    /** 按已认证设备和事件类型维护 SIP 对话，续订和取消复用 Call-ID 和双方标签。 */
    private record SubscriptionKey(String device, VideoSipCommand.Type type) { }
    private record SubscriptionDialog(Dialog dialog, long expiresAt) { }
    private record ActiveDialog(Dialog dialog, Pending pending) { }
    /** 设备反向点播：保留服务端事务，等服务端给出应答再回复；应答后保留对话用于结束。 */
    private static final class DeviceInvite {
        final ServerTransaction transaction;
        final Registration registration;
        final String channelGbId;
        final String callId;
        final long deadline;
        volatile Dialog dialog;
        DeviceInvite(ServerTransaction transaction, Registration registration, String channelGbId,
                String callId, long deadline) {
            this.transaction = transaction; this.registration = registration;
            this.channelGbId = channelGbId; this.callId = callId; this.deadline = deadline;
        }
    }
    public GbSipEngine(Gb28181Properties config, VideoSipBackend backend) { this.config = config; this.backend = backend; }

    /** 建立 UDP 与 TCP 监听点，由外层默认关闭的开关控制。 */
    public synchronized void start() throws Exception {
        if (stack != null) return;
        if (config.getServerId() == null || !config.getServerId().matches("[0-9]{20}")
                || config.getRealm() == null || !config.getRealm().matches("[A-Za-z0-9.-]{1,64}")
                || config.getPort() < 1 || config.getPort() > 65535 || config.getNonceSeconds() < 1)
            throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_START_MESSAGE);
        VideoGatewayTokenUtils.validateGatewayId(config.getGatewayId());
        SipFactory factory = SipFactory.getInstance(); factory.setPathName("gov.nist");
        addresses = factory.createAddressFactory(); headers = factory.createHeaderFactory(); messages = factory.createMessageFactory();
        Properties properties = new Properties();
        properties.setProperty("javax.sip.STACK_NAME", "iot-" + config.getGatewayId() + "-" + UUID.randomUUID());
        properties.setProperty("javax.sip.AUTOMATIC_DIALOG_SUPPORT", "on");
        properties.setProperty("gov.nist.javax.sip.TRACE_LEVEL", "0");
        properties.setProperty("gov.nist.javax.sip.MAX_MESSAGE_SIZE", String.valueOf(config.getMaxXmlBytes() + 16384));
        properties.setProperty("gov.nist.javax.sip.READ_TIMEOUT", "10000");
        properties.setProperty("gov.nist.javax.sip.REENTRANT_LISTENER", "true");
        properties.setProperty("gov.nist.javax.sip.THREAD_POOL_SIZE", "4");
        stack = factory.createSipStack(properties);
        try {
            for (String transport : List.of("UDP", "TCP")) {
                ListeningPoint point = stack.createListeningPoint(config.getBindAddress(), config.getPort(), transport);
                SipProvider provider = stack.createSipProvider(point); provider.addSipListener(this); providers.put(transport, provider);
            }
            platforms = new GbPlatformClient(config, backend, addresses, headers, messages, providers, sequence);
            stack.start(); closed = false;
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> { Thread thread = new Thread(r, "iot-video-sip-expiry"); thread.setDaemon(true); return thread; });
            scheduler.scheduleWithFixedDelay(this::expire, 1, 1, TimeUnit.SECONDS);
            restore();
        } catch (Exception ex) { close(); throw ex; }
    }
    /**
     * 从业务服务恢复本网关的注册登记。
     *
     * <p>只恢复仍在有效期内、且来源地址与传输方式完整的登记；恢复失败只告警，设备仍可重新注册。
     */
    private void restore() {
        if (!config.isRestoreRegistrations()) return;
        List<VideoDeviceCredentials> snapshot;
        try { snapshot = backend.restoreRegistrations(); }
        catch (Exception ex) { log.warn("[restore][注册登记恢复失败，设备将在下次注册后恢复在线]"); return; }
        if (snapshot == null) return;
        long now = System.currentTimeMillis();
        int restored = 0;
        for (VideoDeviceCredentials device : snapshot) {
            if (device == null || device.getGbDeviceId() == null || device.getDeviceId() == null || device.getTenantId() == null
                    || device.getRemoteHost() == null || device.getRemotePort() == null || device.getTransport() == null
                    || device.getExpiresAt() == null || device.getExpiresAt() <= now) continue;
            if (!providers.containsKey(device.getTransport())) continue;
            if (registrations.size() >= config.getMaxDevices()) break;
            Registration registration = new Registration(device,
                    new Source(device.getRemoteHost(), device.getRemotePort(), device.getTransport()),
                    device.getExpiresAt(), "restored-" + UUID.randomUUID(), 0L);
            if (device.getHeartbeatExpiresAt() != null) {
                // 重启后采用最后一次确定的心跳截止时间，不能以恢复时刻当作设备心跳。
                registration.lastSeen = device.getHeartbeatExpiresAt() - heartbeatWindow(device);
            }
            registrations.put(device.getGbDeviceId(), registration);
            restored++;
        }
        if (restored > 0) log.info("[restore][已恢复注册登记 {} 台]", restored);
    }

    private Source source(RequestEvent event) {
        if (!(event instanceof RequestEventExt ext)) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SOURCE_MESSAGE);
        ViaHeader via = (ViaHeader) event.getRequest().getHeader(ViaHeader.NAME);
        String transport = providers.entrySet().stream().filter(entry -> entry.getValue() == event.getSource()).map(Map.Entry::getKey).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SOURCE_MESSAGE_2));
        if (!transport.equalsIgnoreCase(via.getTransport())) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SOURCE_MESSAGE_3);
        // JAIN UDP remotePort 可能来自 Via；packetSource 才是内核收包来源。
        if (event.getRequest() instanceof SIPMessage packet && packet.getPeerPacketSourceAddress() != null && packet.getPeerPacketSourcePort() > 0)
            return new Source(packet.getPeerPacketSourceAddress().getHostAddress(), packet.getPeerPacketSourcePort(), transport);
        return new Source(ext.getRemoteIpAddress(), ext.getRemotePort(), transport);
    }
    private String deviceId(Request request) {
        FromHeader from = (FromHeader) request.getHeader(FromHeader.NAME);
        if (from == null || !(from.getAddress().getURI() instanceof SipURI uri) || uri.getUser() == null || !uri.getUser().matches("[0-9]{20}"))
            throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_DEVICE_ID_MESSAGE);
        return uri.getUser();
    }
    private static String callId(Message message) { return ((CallIdHeader) message.getHeader(CallIdHeader.NAME)).getCallId(); }
    private static long cseq(Message message) { return ((CSeqHeader) message.getHeader(CSeqHeader.NAME)).getSeqNumber(); }
    private void reply(RequestEvent event, int status) throws Exception { reply(event, messages.createResponse(status, event.getRequest())); }
    private void reply(RequestEvent event, Response response) throws Exception {
        ServerTransaction transaction = event.getServerTransaction();
        if (transaction == null) transaction = ((SipProvider) event.getSource()).getNewServerTransaction(event.getRequest());
        ToHeader to = (ToHeader) response.getHeader(ToHeader.NAME);
        if (response.getStatusCode() > 100 && to.getTag() == null) to.setTag(UUID.randomUUID().toString());
        transaction.sendResponse(response);
    }
    /** 读取报文对端的国标编码，用于区分设备接入与上级平台级联。 */
    private String peerId(Request request) {
        FromHeader from = (FromHeader) request.getHeader(FromHeader.NAME);
        if (from == null || !(from.getAddress().getURI() instanceof SipURI uri)) return null;
        return uri.getUser();
    }

    /** 下发级联命令：注册、保活、目录应答与通知、点播应答、结束推流。 */
    public void platformCommand(VideoPlatformCommand command) {
        if (closed || platforms == null) throw new IllegalStateException(ErrorCodeConstants.GB_SIP_ENGINE_PLATFORM_COMMAND_MESSAGE);
        if (command == null || !config.getGatewayId().equals(command.getGatewayId()))
            throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_PLATFORM_COMMAND_MESSAGE_2);
        try { platforms.command(command); }
        catch (RuntimeException ex) { throw ex; }
        catch (Exception ex) { throw new IllegalStateException(ErrorCodeConstants.GB_SIP_ENGINE_PLATFORM_COMMAND_MESSAGE_3, ex); }
    }

    @Override public void processRequest(RequestEvent event) {
        if (closed) return;
        try {
            // 上级平台发来的请求走级联链路：它们的对端编码是已登记的上级平台编码，不是本平台的设备。
            String peer = peerId(event.getRequest());
            if (platforms != null && platforms.handles(peer)) {
                ServerTransaction transaction = event.getServerTransaction();
                if (transaction == null && !Request.ACK.equals(event.getRequest().getMethod()))
                    transaction = ((SipProvider) event.getSource()).getNewServerTransaction(event.getRequest());
                platforms.handleRequest(event, peer, transaction);
                return;
            }
            switch (event.getRequest().getMethod()) {
                case Request.REGISTER -> register(event);
                // 订阅建立后，设备的目录变化、告警与位置通过对话内 NOTIFY 上报，报文体与 MESSAGE 相同。
                case Request.MESSAGE, Request.NOTIFY -> incomingMessage(event);
                // 语音广播由设备反向发起点播，平台据此把音频发给设备。
                case Request.INVITE -> deviceInvite(event);
                case Request.BYE -> remoteBye(event);
                case Request.OPTIONS -> reply(event, 200);
                case Request.ACK -> acknowledgeDeviceBroadcast(event);
                default -> reply(event, 405);
            }
        } catch (IllegalArgumentException ex) {
            try { reply(event, 400); } catch (Exception ignored) { log.debug("[processRequest][无效信令响应失败]"); }
        } catch (Exception ex) {
            log.warn("[processRequest][信令处理失败，类型{}]", ex.getClass().getSimpleName());
            try { reply(event, 503); } catch (Exception ignored) { log.debug("[processRequest][失败响应发送失败]"); }
        }
    }
    private void challenge(RequestEvent event, String device, Source source) throws Exception {
        if (challenges.size() >= config.getMaxDevices() * 2) { reply(event, 503); return; }
        String nonce = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        challenges.put(nonce, new Challenge(device, source, System.currentTimeMillis() + config.getNonceSeconds() * 1000L));
        Response response = messages.createResponse(401, event.getRequest());
        WWWAuthenticateHeader auth = headers.createWWWAuthenticateHeader("Digest");
        auth.setRealm(config.getRealm()); auth.setNonce(nonce); auth.setAlgorithm("MD5"); auth.setQop("auth");
        response.setHeader(auth); reply(event, response);
    }
    private synchronized void register(RequestEvent event) throws Exception {
        Request request = event.getRequest(); String id = deviceId(request); Source source = source(event);
        AuthorizationHeader auth = (AuthorizationHeader) request.getHeader(AuthorizationHeader.NAME);
        if (auth == null) { challenge(event, id, source); return; }
        Challenge nonce = challenges.get(auth.getNonce());
        if (nonce == null || nonce.expiresAt <= System.currentTimeMillis() || !nonce.device.equals(id) || !nonce.source.equals(source)) {
            challenge(event, id, source); return;
        }
        // 随机数只认一次；复用（常见于设备用上一轮随机数发注销）就重新质询，不能直接拒绝，否则设备注销不掉、每分钟重试一轮
        if (nonce.used) { challenge(event, id, source); return; }
        if (!"Digest".equalsIgnoreCase(auth.getScheme()) || !id.equals(auth.getUsername()) || !config.getRealm().equals(auth.getRealm())
                || auth.getURI() == null || !request.getRequestURI().toString().equals(auth.getURI().toString())
                || (auth.getAlgorithm() != null && !"MD5".equalsIgnoreCase(auth.getAlgorithm()))
                || (auth.getQop() != null && (!"auth".equals(auth.getQop()) || auth.getNonceCount() != 1 || auth.getCNonce() == null))) {
            reply(event, 403); return;
        }
        int requested = request.getExpires() == null ? 3600 : request.getExpires().getExpires();
        ContactHeader contact = (ContactHeader) request.getHeader(ContactHeader.NAME);
        if (contact != null && contact.getExpires() >= 0) requested = contact.getExpires();
        VideoSipAuthenticate input = new VideoSipAuthenticate().setGatewayId(config.getGatewayId()).setGbDeviceId(id)
                .setUsername(id).setRealm(auth.getRealm()).setNonce(auth.getNonce()).setUri(auth.getURI().toString())
                .setMethod(Request.REGISTER).setResponse(auth.getResponse()).setAlgorithm("MD5").setQop(auth.getQop())
                .setNc(auth.getQop() == null ? null : String.format("%08x", auth.getNonceCount())).setCnonce(auth.getCNonce())
                .setTransport(source.transport()).setRemoteHost(source.host()).setRemotePort(source.port())
                .setExpires(requested).setLocalHost(config.getAdvertisedAddress());
        VideoDeviceCredentials device;
        try { device = backend.authenticate(input); } catch (Exception ex) { reply(event, 403); return; }
        if (device == null || device.getTenantId() == null || device.getDeviceId() == null || !id.equals(device.getGbDeviceId())) { reply(event, 403); return; }
        int expires = requested;
        expires = Math.min(Math.max(expires, 0), device.getExpires() == null ? 3600 : device.getExpires());
        Registration old = registrations.get(id);
        if (old != null && old.registerCall.equals(callId(request)) && cseq(request) <= old.registerSequence) { reply(event, 500); return; }
        if (old == null && registrations.size() >= config.getMaxDevices()) { reply(event, 503); return; }
        Registration registration = new Registration(device, source, System.currentTimeMillis() + expires * 1000L, callId(request), cseq(request));
        backend.event(event(registration, expires == 0 ? VideoGatewayEvent.Type.UNREGISTERED : VideoGatewayEvent.Type.REGISTERED)
                .setSipRegistrationExpiresAt(registration.expiresAt));
        nonce.used = true;
        if (expires == 0) registrations.remove(id); else registrations.put(id, registration);
        Response response = messages.createResponse(200, request); response.setHeader(headers.createExpiresHeader(expires));
        if (contact != null) { ContactHeader echo = (ContactHeader) contact.clone(); echo.setExpires(expires); response.setHeader(echo); }
        // 兼容 WVP 配置，部分摄像机会根据注册响应中的 Date 自动校时。
        if (!config.isDisableDateHeader()) {
            gov.nist.javax.sip.header.SIPDateHeader date = new gov.nist.javax.sip.header.SIPDateHeader();
            date.setDate(new GbSipDate(System.currentTimeMillis()));
            response.setHeader(date);
        }
        reply(event, response);
    }
    private Registration authenticated(RequestEvent event) {
        Registration registration = registrations.get(deviceId(event.getRequest()));
        if (registration == null || registration.expiresAt <= System.currentTimeMillis()) return null;
        Source current = source(event);
        if (!registration.source.equals(current)) {
            // 设备经 NAT 时源端口会变化，WVP 允许按新来源继续心跳；关闭该开关则必须重新注册。
            if (!config.isAllowAddressChange() || !registration.source.transport().equals(current.transport())) return null;
            registration.source = current;
        }
        return registration;
    }
    private void incomingMessage(RequestEvent request) throws Exception {
        Registration registration = authenticated(request);
        if (registration == null) { reply(request, 403); return; }
        GbXmlCodec.Message xml = GbXmlCodec.parse(request.getRequest().getRawContent(), config.getMaxXmlBytes(),
                registration.device.getCharset());
        if ("Keepalive".equals(xml.cmdType()) && "Notify".equals(xml.root())) {
            if (!registration.device.getGbDeviceId().equals(xml.deviceId())) { reply(request, 403); return; }
            backend.event(event(registration, VideoGatewayEvent.Type.HEARTBEAT));
            registration.lastSeen = System.currentTimeMillis(); reply(request, 200); return;
        }
        // 设备主动上报：告警、移动位置与目录变化。归属以认证连接为准，报文自报的编码只作为通道线索。
        if ("Notify".equals(xml.root())) {
            VideoGatewayEvent.Type type = switch (xml.cmdType()) {
                case "Alarm" -> VideoGatewayEvent.Type.ALARM;
                case "MobilePosition" -> VideoGatewayEvent.Type.MOBILE_POSITION;
                case "Catalog" -> VideoGatewayEvent.Type.CATALOG_NOTIFY;
                // 回放/下载播放完毕由设备上报 MediaStatus(NotifyType=121)，据此收敛会话。
                case "MediaStatus" -> VideoGatewayEvent.Type.MEDIA_STATUS;
                default -> null;
            };
            if (type == null) { reply(request, 400); return; }
            if (type == VideoGatewayEvent.Type.MEDIA_STATUS) {
                ActiveDialog dialog = dialogs.values().stream()
                        .filter(value -> value.dialog().getCallId().getCallId().equals(callId(request.getRequest())))
                        .findFirst().orElse(null);
                if (dialog != null)
                    backend.event(event(dialog.pending(), VideoGatewayEvent.Type.MEDIA_STATUS).setPayload(xml.fields()));
                reply(request, 200); return;
            }
            VideoGatewayEvent notify = event(registration, type);
            if (type == VideoGatewayEvent.Type.CATALOG_NOTIFY) {
                if (xml.items().size() > config.getMaxItems()) { reply(request, 400); return; }
                notify.setItems(xml.items()).setTotal(xml.items().size());
            } else {
                notify.setPayload(xml.fields());
                if (!registration.device.getGbDeviceId().equals(xml.deviceId())) notify.setChannelGbId(xml.deviceId());
            }
            backend.event(notify); reply(request, 200); return;
        }
        if (!"Response".equals(xml.root())) { reply(request, 400); return; }
        // 单对象查询结果：按 SN 关联本网关已发命令，成功后结束等待。
        VideoGatewayEvent.Type single = switch (xml.cmdType()) {
            case "DeviceInfo" -> VideoGatewayEvent.Type.DEVICE_INFO;
            case "DeviceStatus" -> VideoGatewayEvent.Type.DEVICE_STATUS;
            case "ConfigDownload" -> VideoGatewayEvent.Type.CONFIG;
            case "DeviceControl", "DeviceConfig" -> VideoGatewayEvent.Type.CONTROL_RESULT;
            case "PresetQuery" -> VideoGatewayEvent.Type.PRESET_LIST;
            case "MobilePosition" -> VideoGatewayEvent.Type.MOBILE_POSITION;
            default -> null;
        };
        if (single != null) {
            Pending task = queries.get(registration.device.getGbDeviceId() + ":" + xml.sn());
            if (task == null || !task.registration.device.getDeviceId().equals(registration.device.getDeviceId())
                    || !Objects.equals(task.registration.device.getRegistrationId(), registration.device.getRegistrationId())
                    || task.deadline <= System.currentTimeMillis()) { reply(request, 403); return; }
            boolean positionQuery = task.command.getType() == VideoSipCommand.Type.POSITION_QUERY;
            if (positionQuery != (single == VideoGatewayEvent.Type.MOBILE_POSITION)
                    || positionQuery && !Objects.equals(task.command.getChannelGbId(), xml.deviceId())) {
                reply(request, 403); return;
            }
            // 预置位查询的结果在 PresetList 里，按条目返回；其余单对象结果放在 payload。
            backend.event(event(task, single).setPayload(xml.fields())
                    .setChannelGbId(single == VideoGatewayEvent.Type.MOBILE_POSITION ? task.command.getChannelGbId() : null)
                    .setItems(single == VideoGatewayEvent.Type.PRESET_LIST || !xml.items().isEmpty() ? xml.items() : null)
                    .setTotal(single == VideoGatewayEvent.Type.PRESET_LIST || !xml.items().isEmpty() ? xml.items().size() : null));
            remove(task); reply(request, 200); return;
        }
        if (!"Catalog".equals(xml.cmdType()) && !"RecordInfo".equals(xml.cmdType()) && !"Alarm".equals(xml.cmdType())) { reply(request, 400); return; }
        Pending query = queries.get(registration.device.getGbDeviceId() + ":" + xml.sn());
        if (query != null && query.command.getType() == VideoSipCommand.Type.POSITION_QUERY) {
            reply(request, 403); return;
        }
        if (query == null || !query.registration.device.getDeviceId().equals(registration.device.getDeviceId())
                || !Objects.equals(query.registration.device.getRegistrationId(), registration.device.getRegistrationId())
                || !query.registration.source.equals(registration.source) || query.deadline <= System.currentTimeMillis()) { reply(request, 403); return; }
        VideoSipCommand.Type queried = query.command.getType();
        boolean catalog = queried == VideoSipCommand.Type.CATALOG;
        boolean alarms = queried == VideoSipCommand.Type.ALARM_QUERY;
        // 目录与报警是设备级查询，录像是通道级查询；应答的 DeviceID 必须与被查对象一致。
        String expectedId = catalog || alarms ? registration.device.getGbDeviceId() : query.command.getChannelGbId();
        String expectedCmd = catalog ? "Catalog" : alarms ? "Alarm" : "RecordInfo";
        if (!Objects.equals(expectedId, xml.deviceId()) || !expectedCmd.equals(xml.cmdType())) { reply(request, 403); return; }
        synchronized (query) {
            if (xml.total() == null || xml.total() < 0 || xml.total() > config.getMaxItems()
                    || (query.total != null && !query.total.equals(xml.total()))) { reply(request, 400); return; }
            List<Map<String, String>> fresh = new ArrayList<>(); Set<String> current = new HashSet<>();
            for (Map<String, String> item : xml.items()) {
                String channel = item.get("DeviceID");
                // 目录条目可能是行政区划或业务分组节点，编码长度不是 20 位；录像条目必须是被查询的通道；
                // 报警条目带的是产生报警的通道编码，可以不是被查设备本身。
                if (channel == null || !channel.matches("[0-9]{2,20}")
                        || (!catalog && !alarms && !channel.equals(expectedId))) { reply(request, 400); return; }
                String key = catalog ? channel
                        : alarms ? channel + ":" + item.get("AlarmTime") + ":" + item.get("AlarmType") + ":" + item.get("AlarmDescription")
                        : channel + ":" + item.get("StartTime") + ":" + item.get("EndTime") + ":" + item.get("FilePath");
                if (!query.seen.contains(key) && current.add(key)) fresh.add(item);
            }
            if (query.seen.size() + current.size() > xml.total()) { reply(request, 400); return; }
            if (!fresh.isEmpty() || xml.total() == 0)
                backend.event(event(query,
                        catalog ? VideoGatewayEvent.Type.CATALOG
                                : alarms ? VideoGatewayEvent.Type.ALARM_LIST
                                        : VideoGatewayEvent.Type.RECORD_INFO)
                        .setItems(fresh).setTotal(xml.total()));
            query.total = xml.total(); query.seen.addAll(current);
            // 分片到达即顺延等待期限，避免大目录在固定期限内被截断；总时长仍受 hardDeadline 约束。
            query.deadline = Math.min(query.hardDeadline, System.currentTimeMillis() + config.getFragmentIdleSeconds() * 1000L);
            // 完成后保留关联直到命令期限，重复分片仍返回 200，但不会重复写入。
            reply(request, 200);
        }
    }
    /**
     * 设备反向发起的点播。
     *
     * <p>只受理已认证设备发来的请求，且必须来自它当前的注册来源；解析出设备的收流地址、端口与 SSRC 交给服务端，
     * 由服务端决定发什么音频、从哪个媒体节点发。先回 100，等服务端应答，不在这里替业务做判断。
     */
    private void deviceInvite(RequestEvent event) throws Exception {
        Registration registration = authenticated(event);
        if (registration == null) { reply(event, 403); return; }
        if (deviceInvites.size() >= config.getMaxDevices()) { reply(event, 486); return; }
        ServerTransaction transaction = event.getServerTransaction();
        if (transaction == null) transaction = ((SipProvider) event.getSource()).getNewServerTransaction(event.getRequest());
        Request request = event.getRequest();
        String channel = null;
        ToHeader to = (ToHeader) request.getHeader(ToHeader.NAME);
        if (to != null && to.getAddress().getURI() instanceof SipURI uri) channel = uri.getUser();
        VideoGatewayEvent value = event(registration, VideoGatewayEvent.Type.DEVICE_INVITE)
                .setCallId(callId(request)).setChannelGbId(channel);
        if (!readDeviceOffer(request, value)) { transaction.sendResponse(messages.createResponse(400, request)); return; }
        String inviteId = UUID.randomUUID().toString().replace("-", "");
        deviceInvites.put(inviteId, new DeviceInvite(transaction, registration, channel, callId(request),
                System.currentTimeMillis() + config.getCommandTimeoutSeconds() * 1000L));
        transaction.sendResponse(messages.createResponse(100, request));
        safeEvent(value.setInviteId(inviteId));
    }

    /** 应答设备的反向点播：200 带发流 SDP，或按服务端判定的失败码拒绝。 */
    private void answerDeviceInvite(VideoSipCommand command) throws Exception {
        DeviceInvite invite = command.getInviteId() == null ? null : deviceInvites.get(command.getInviteId());
        if (invite == null) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_ANSWER_DEVICE_INVITE_MESSAGE);
        if (!Objects.equals(invite.registration.device.getDeviceId(), command.getDeviceId())
                || !Objects.equals(invite.registration.device.getTenantId(), command.getTenantId()))
            throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_ANSWER_DEVICE_INVITE_MESSAGE_2);
        int status = command.getStatusCode() == null ? 200 : command.getStatusCode();
        Response response = messages.createResponse(status, invite.transaction.getRequest());
        ToHeader to = (ToHeader) response.getHeader(ToHeader.NAME);
        if (to.getTag() == null) to.setTag(UUID.randomUUID().toString());
        if (status < 300 && command.getSdp() != null) {
            SipURI contact = addresses.createSipURI(config.getServerId(), config.getAdvertisedAddress());
            contact.setPort(config.getPort());
            response.setHeader(headers.createContactHeader(addresses.createAddress(contact)));
            response.setContent(command.getSdp().getBytes(StandardCharsets.UTF_8),
                    headers.createContentTypeHeader("application", "sdp"));
        }
        invite.transaction.sendResponse(response);
        if (status < 300) invite.dialog = invite.transaction.getDialog();
        else deviceInvites.remove(command.getInviteId(), invite);
    }

    /** 仅转发属于原设备、原对话和 INVITE 序号的 ACK。 */
    private void acknowledgeDeviceBroadcast(RequestEvent event) {
        Request request = event.getRequest();
        Dialog dialog = event.getDialog();
        if (dialog == null) return;
        deviceInvites.forEach((id, invite) -> {
            if (invite.dialog == null || !invite.dialog.getDialogId().equals(dialog.getDialogId())
                    || !invite.callId.equals(callId(request))
                    || !invite.registration.source.equals(source(event))
                    || cseq(invite.transaction.getRequest()) != cseq(request)) return;
            safeEvent(event(invite.registration, VideoGatewayEvent.Type.DEVICE_INVITE_ACK)
                    .setInviteId(id).setCallId(invite.callId));
        });
    }

    /** 结束设备的反向点播：已应答的发 BYE，未应答的直接回绝。 */
    private void stopDeviceInvite(VideoSipCommand command) throws Exception {
        DeviceInvite invite = command.getInviteId() == null ? null : deviceInvites.remove(command.getInviteId());
        if (invite == null) return;
        if (!Objects.equals(invite.registration.device.getDeviceId(), command.getDeviceId())
                || !Objects.equals(invite.registration.device.getTenantId(), command.getTenantId())) {
            deviceInvites.put(command.getInviteId(), invite);
            throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_ANSWER_DEVICE_INVITE_MESSAGE_2);
        }
        if (invite.dialog == null) {
            invite.transaction.sendResponse(messages.createResponse(486, invite.transaction.getRequest()));
            return;
        }
        Request bye = invite.dialog.createRequest(Request.BYE);
        routeDeviceDialog(bye, invite.registration);
        invite.dialog.sendRequest(providers.get(invite.registration.source.transport()).getNewClientTransaction(bye));
    }

    /**
     * 解析设备点播 SDP 里的收流参数。
     *
     * <p>收流地址只接受设备当前注册来源的地址：SDP 里写别人的地址就等于让平台把音频发到第三方，
     * 这是设备自报内容，不能直接采信。
     */
    private boolean readDeviceOffer(Request request, VideoGatewayEvent value) {
        byte[] raw = request.getRawContent();
        if (raw == null || raw.length > config.getMaxXmlBytes()) return false;
        String host = null, ssrc = null, session = null, setup = null;
        Integer port = null;
        boolean tcp = false;
        for (String line : new String(raw, StandardCharsets.UTF_8).split("\r?\n")) {
            String item = line.trim();
            if (item.startsWith("c=IN IP4 ")) host = item.substring(9).trim();
            else if (item.startsWith("s=")) session = item.substring(2).trim();
            else if (item.startsWith("y=")) ssrc = item.substring(2).trim();
            else if (item.startsWith("a=setup:")) setup = item.substring(8).trim();
            else if (item.startsWith("m=audio ") || item.startsWith("m=video ")) {
                String[] parts = item.split("\\s+");
                if (parts.length < 3) return false;
                try { port = Integer.parseInt(parts[1]); } catch (NumberFormatException ex) { return false; }
                tcp = parts[2].startsWith("TCP");
            }
        }
        if (host == null || port == null || port < 1 || port > 65535) return false;
        if (ssrc != null && !ssrc.matches("[0-9]{1,10}")) return false;
        value.setRtpHost(host).setRtpPort(port).setSsrc(ssrc).setSessionName(session)
                .setStreamMode(!tcp ? "UDP" : "active".equals(setup) ? "TCP-ACTIVE" : "TCP-PASSIVE");
        return true;
    }

    private void remoteBye(RequestEvent event) throws Exception {
        Registration registration = authenticated(event);
        if (registration == null) { reply(event, 403); return; }
        // 设备挂断语音广播：告诉服务端这一路结束，好让它停止发流并释放登记。
        String broadcast = deviceInvites.entrySet().stream()
                .filter(entry -> entry.getValue().callId.equals(callId(event.getRequest()))
                        && entry.getValue().registration.device.getDeviceId().equals(registration.device.getDeviceId()))
                .map(Map.Entry::getKey).findFirst().orElse(null);
        if (broadcast != null) {
            deviceInvites.remove(broadcast);
            reply(event, 200);
            safeEvent(event(registration, VideoGatewayEvent.Type.SESSION_ENDED).setInviteId(broadcast)
                    .setCallId(callId(event.getRequest())));
            return;
        }
        ActiveDialog dialog = dialogs.values().stream().filter(value -> value.dialog().getCallId().getCallId().equals(callId(event.getRequest()))).findFirst().orElse(null);
        if (dialog == null || !dialog.pending().registration.device.getDeviceId().equals(registration.device.getDeviceId()) || event.getDialog() == null
                || !dialog.dialog().getDialogId().equals(event.getDialog().getDialogId())) { reply(event, 481); return; }
        backend.event(event(dialog.pending(), VideoGatewayEvent.Type.SESSION_ENDED));
        dialogs.remove(dialog.pending().command.getSessionId(), dialog); remove(dialog.pending()); reply(event, 200);
    }
    private VideoGatewayEvent event(Registration registration, VideoGatewayEvent.Type type) {
        return new VideoGatewayEvent().setGatewayId(config.getGatewayId()).setTenantId(registration.device.getTenantId())
                .setRegistrationId(registration.device.getRegistrationId())
                .setDeviceId(registration.device.getDeviceId()).setGbDeviceId(registration.device.getGbDeviceId()).setType(type)
                .setTransport(registration.source.transport()).setRemoteHost(registration.source.host()).setRemotePort(registration.source.port()).setTimestamp(System.currentTimeMillis());
    }
    private VideoGatewayEvent event(Pending pending, VideoGatewayEvent.Type type) {
        return event(pending.registration, type).setRequestId(pending.command.getRequestId()).setSessionId(pending.command.getSessionId())
                .setCallId(pending.transaction == null ? null : callId(pending.transaction.getRequest()));
    }
    private final Map<String, Long> ptzVersions = new ConcurrentHashMap<>();
    /** 下行只接受本实例已认证且租户归属一致的连接。 */
    public synchronized void command(VideoSipCommand command) {
        if (closed || command == null || command.getRequestId() == null || command.getType() == null || !config.getGatewayId().equals(command.getGatewayId()))
            throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_COMMAND_MESSAGE);
        if (acceptedCommands.containsKey(command.getRequestId())) return;
        Registration registration = registrations.get(command.getGbDeviceId());
        if (registration == null || registration.expiresAt <= System.currentTimeMillis()
                || !Objects.equals(registration.device.getDeviceId(), command.getDeviceId()) || !Objects.equals(registration.device.getTenantId(), command.getTenantId()))
            throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_COMMAND_MESSAGE_2);
        if (pending.size() >= config.getMaxDevices() * 2 || acceptedCommands.size() >= config.getMaxDevices() * 10) throw new IllegalStateException(ErrorCodeConstants.GB_SIP_ENGINE_COMMAND_MESSAGE_3);
        String sn = String.valueOf(sequence.incrementAndGet() % 1000000000L);
        boolean fragmented = command.getType() == VideoSipCommand.Type.CATALOG
                || command.getType() == VideoSipCommand.Type.RECORD_QUERY
                || command.getType() == VideoSipCommand.Type.ALARM_QUERY;
        long now = System.currentTimeMillis();
        // 目录与录像查询按“首片等待 + 片间空闲”控制，其余命令用统一命令期限。
        Pending task = fragmented
                ? new Pending(command, registration, now + config.getFirstFragmentSeconds() * 1000L,
                        now + config.getFragmentMaxSeconds() * 1000L, sn)
                : new Pending(command, registration, now + config.getCommandTimeoutSeconds() * 1000L, sn);
        try {
            if (command.getType() == VideoSipCommand.Type.BYE) { terminate(task); acceptedCommands.put(command.getRequestId(), System.currentTimeMillis()); return; }
            if (command.getType() == VideoSipCommand.Type.PLAYBACK_CONTROL) { playbackControl(task); acceptedCommands.put(command.getRequestId(), System.currentTimeMillis()); return; }
            if (command.getType() == VideoSipCommand.Type.BROADCAST_ANSWER) { answerDeviceInvite(command); acceptedCommands.put(command.getRequestId(), System.currentTimeMillis()); return; }
            if (command.getType() == VideoSipCommand.Type.BROADCAST_STOP) { stopDeviceInvite(command); acceptedCommands.put(command.getRequestId(), System.currentTimeMillis()); return; }
            boolean invite = command.getType() == VideoSipCommand.Type.INVITE
                    || command.getType() == VideoSipCommand.Type.PLAYBACK
                    || command.getType() == VideoSipCommand.Type.DOWNLOAD
                    || command.getType() == VideoSipCommand.Type.TALK;
            boolean subscribe = subscribeEvent(command.getType()) != null;
            boolean deviceScoped = subscribe || switch (command.getType()) {
                case CATALOG, DEVICE_INFO, DEVICE_STATUS, CONFIG_DOWNLOAD, DEVICE_CONFIG, ALARM_QUERY, ALARM_FORWARD -> true;
                // 位置查询按通道下发：车载设备的位置挂在通道上。
                case POSITION_QUERY -> false;
                // 广播按通道喊话；设备没有通道级编码时由服务端传设备编码。
                case BROADCAST -> false;
                // 设备级控制（重启等）不带通道号；带通道号时按通道下发。
                case DEVICE_CONTROL -> command.getChannelGbId() == null;
                default -> false;
            };
            String target = deviceScoped ? command.getGbDeviceId() : command.getChannelGbId();
            if (target == null || !target.matches("[0-9]{20}")) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_COMMAND_MESSAGE_4);
            if (invite && (command.getSessionId() == null || dialogs.containsKey(command.getSessionId()))) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_COMMAND_MESSAGE_5);
            // 预置位查询由已注册父设备接收，XML中的DeviceID仍是被查通道；沿用原平台的设备寻址方式。
            String recipient = command.getType() == VideoSipCommand.Type.PRESET_QUERY ? command.getGbDeviceId() : target;
            SubscriptionKey subscriptionKey = new SubscriptionKey(command.getGbDeviceId(), command.getType());
            SubscriptionDialog subscription = subscribe ? subscriptions.get(subscriptionKey) : null;
            Dialog subscriptionDialog = subscription != null && subscription.expiresAt() > now
                    ? subscription.dialog() : null;
            Request request = subscriptionDialog == null
                    ? request(registration, recipient, invite ? Request.INVITE : subscribe ? Request.SUBSCRIBE : Request.MESSAGE)
                    : subscriptionDialog.createRequest(Request.SUBSCRIBE);
            if (subscriptionDialog != null) routeDeviceDialog(request, registration);
            if (invite) request.setContent(sdp(command), headers.createContentTypeHeader("application", "sdp"));
            else {
                int expires = command.getExpires() == null ? 3600 : command.getExpires();
                if (subscribe && (expires < 0 || expires > 86400)) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_COMMAND_MESSAGE_6);
                String body = switch (command.getType()) {
                    case CATALOG -> GbXmlCodec.query("Catalog", sn, target, "");
                    case DEVICE_INFO -> GbXmlCodec.query("DeviceInfo", sn, target, "");
                    case DEVICE_STATUS -> GbXmlCodec.query("DeviceStatus", sn, target, "");
                    case CONFIG_DOWNLOAD -> GbXmlCodec.query("ConfigDownload", sn, target, "<ConfigType>BasicParam</ConfigType>");
                    case SUBSCRIBE_CATALOG -> GbXmlCodec.query("Catalog", sn, target, "");
                    case SUBSCRIBE_ALARM -> GbXmlCodec.query("Alarm", sn, target,
                            "<StartAlarmPriority>0</StartAlarmPriority><EndAlarmPriority>0</EndAlarmPriority><AlarmMethod>0</AlarmMethod>");
                    case SUBSCRIBE_POSITION -> GbXmlCodec.query("MobilePosition", sn, target,
                            "<Interval>" + Math.max(1, command.getInterval() == null ? 5 : command.getInterval()) + "</Interval>");
                    case RECORD_QUERY -> GbXmlCodec.query("RecordInfo", sn, target, "<StartTime>" + time(command.getStartTime()) + "</StartTime><EndTime>" + time(command.getEndTime()) + "</EndTime><Secrecy>0</Secrecy><Type>all</Type>");
                    case PRESET_QUERY -> GbXmlCodec.query("PresetQuery", sn, target, "");
                    // 设备基本参数下发用 Control 根节点，设备回 DeviceConfig 应答表示是否接受。
                    case DEVICE_CONFIG -> GbXmlCodec.query("DeviceConfig", sn, target,
                            GbXmlCodec.basicParam(command.getParams()));
                    // 历史报警查询是设备级分片应答，与目录、录像查询同一套关联与顺延机制。
                    // 实时位置：一次性查询，设备回一条 MobilePosition 应答。
                    case POSITION_QUERY -> GbXmlCodec.query("MobilePosition", sn, target,
                            "<Interval>" + Math.max(1, command.getInterval() == null ? 5 : command.getInterval()) + "</Interval>");
                    case ALARM_FORWARD -> GbXmlCodec.forwardAlarm(sn, target, command.getParams());
                    case ALARM_QUERY -> GbXmlCodec.query("Alarm", sn, target,
                            GbXmlCodec.alarmQuery(command.getParams(), time(command.getStartTime()), time(command.getEndTime())));
                    // 语音广播是通知不是查询：平台报自己的编码，目标是要喊话的通道。
                    case BROADCAST -> GbXmlCodec.notify("Broadcast", sn, config.getServerId(), target);
                    case DEVICE_CONTROL -> GbXmlCodec.query("DeviceControl", sn, target,
                            GbXmlCodec.control(command.getControlType(), command.getParams())
                                    + "<Info><ControlPriority>5</ControlPriority></Info>");
                    case PTZ -> GbXmlCodec.query("DeviceControl", sn, target, "<PTZCmd>" + ptz(command.getPtzCommand()) + "</PTZCmd><Info><ControlPriority>5</ControlPriority></Info>");
                    default -> throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_COMMAND_MESSAGE_7);
                };
                Charset charset = Charset.forName(registration.device.getCharset() == null ? "GB2312" : registration.device.getCharset());
                body = body.replace("encoding=\"UTF-8\"", "encoding=\"" + charset.name() + "\"");
                if (subscribe) {
                    request.addHeader(headers.createEventHeader(subscribeEvent(command.getType())));
                    request.setExpires(headers.createExpiresHeader(expires));
                }
                request.setContent(body.getBytes(charset), headers.createContentTypeHeader("Application", "MANSCDP+xml"));
            }
            ClientTransaction transaction = providers.get(registration.source.transport()).getNewClientTransaction(request);
            task.transaction = transaction; transaction.setApplicationData(task); pending.put(callId(request), task);
            if (needsSnCorrelation(command.getType())) queries.put(registration.device.getGbDeviceId() + ":" + sn, task);
            if (subscriptionDialog == null) transaction.sendRequest();
            else subscriptionDialog.sendRequest(transaction);
            if (Request.INVITE.equals(request.getMethod())) {
                log.info("[invite][会话{} 已发送国标点播请求]", command.getSessionId());
            }
            acceptedCommands.put(command.getRequestId(), System.currentTimeMillis());
            // 只有方向、变倍、聚焦、光圈这类“按住才动”的指令需要兜底停止；
            // 预置位、巡航、扫描、辅助开关是一次性动作，补发停止会打断设备正在执行的动作。
            if (command.getType() == VideoSipCommand.Type.PTZ && continuousMotion(command.getPtzCommand()))
                autoStop(command);
        } catch (Exception ex) { remove(task); safeEvent(event(task, VideoGatewayEvent.Type.SIP_FAILED).setReason(com.mlr.module.iot.gateway.constants.ErrorCodeConstants.GB_SIP_ENGINE_COMMAND_MESSAGE_9)); throw new IllegalStateException(ErrorCodeConstants.GB_SIP_ENGINE_COMMAND_MESSAGE_8, ex); }
    }
    /** 订阅类命令对应的 SIP Event 头；非订阅命令返回空。国标移动位置订阅使用 presence 事件。 */
    private static String subscribeEvent(VideoSipCommand.Type type) {
        return switch (type) {
            case SUBSCRIBE_CATALOG -> "Catalog";
            case SUBSCRIBE_ALARM -> "Alarm";
            case SUBSCRIBE_POSITION -> "presence";
            default -> null;
        };
    }

    /**
     * 需要按 SN 关联设备应答的命令。
     *
     * <p>分片结果、单对象查询结果、预置位列表都要等设备回 MESSAGE；设备控制若回了应答也按 SN 关联，
     * 没回应答时不把“未回应”当成失败，由业务侧按 200 判定已接收。
     */
    private static boolean needsSnCorrelation(VideoSipCommand.Type type) {
        return switch (type) {
            // 历史报警查询是分片应答、设备配置下发回 DeviceConfig 应答，都得按 SN 关联；漏登记时应答被回 403、任务完不成。
            case CATALOG, RECORD_QUERY, DEVICE_INFO, DEVICE_STATUS, CONFIG_DOWNLOAD,
                            PRESET_QUERY, DEVICE_CONTROL, DEVICE_CONFIG, ALARM_QUERY, POSITION_QUERY ->
                    true;
            default -> false;
        };
    }

    /** 指令码小于 0x40 为方向与变倍，0x41~0x49 为聚焦与光圈，这两类才是持续运动。 */
    private static boolean continuousMotion(String ptzCommand) {
        if (ptzCommand == null || !ptzCommand.matches("(?i)[0-9a-f]{16}")) return false;
        int code = Integer.parseInt(ptzCommand.substring(6, 8), 16);
        return code != 0 && code < 0x4A;
    }

    private void autoStop(VideoSipCommand command) {
        String key = command.getGbDeviceId() + ":" + command.getChannelGbId(); long version = sequence.incrementAndGet();
        ptzVersions.put(key, version);
        if ("A50F0100000000B5".equalsIgnoreCase(command.getPtzCommand())) { ptzVersions.remove(key, version); return; }
        scheduler.schedule(() -> {
            synchronized (this) {
                if (closed || !ptzVersions.remove(key, version)) return;
                try { command(new VideoSipCommand().setRequestId(UUID.randomUUID().toString()).setGatewayId(config.getGatewayId())
                        .setTenantId(command.getTenantId()).setDeviceId(command.getDeviceId()).setGbDeviceId(command.getGbDeviceId())
                        .setChannelGbId(command.getChannelGbId()).setType(VideoSipCommand.Type.PTZ).setPtzCommand("A50F0100000000B5")); }
                catch (Exception ex) { log.warn("[autoStop][云台自动停止发送失败]"); }
            }
        }, 1, TimeUnit.SECONDS);
    }
    private Request request(Registration registration, String target, String method) throws Exception {
        SipURI uri = addresses.createSipURI(target, registration.source.host()); uri.setPort(registration.source.port()); uri.setTransportParam(registration.source.transport());
        Address from = addresses.createAddress(addresses.createSipURI(config.getServerId(), config.getRealm()));
        Address to = addresses.createAddress(addresses.createSipURI(target, config.getRealm()));
        ViaHeader via = headers.createViaHeader(config.getAdvertisedAddress(), config.getPort(), registration.source.transport(), null); via.setRPort();
        Request request = messages.createRequest(uri, method, providers.get(registration.source.transport()).getNewCallId(), headers.createCSeqHeader(sequence.incrementAndGet(), method),
                headers.createFromHeader(from, UUID.randomUUID().toString()), headers.createToHeader(to, null), new ArrayList<>(List.of(via)), headers.createMaxForwardsHeader(70));
        SipURI contact = addresses.createSipURI(config.getServerId(), config.getAdvertisedAddress()); contact.setPort(config.getPort()); contact.setTransportParam(registration.source.transport());
        request.setHeader(headers.createContactHeader(addresses.createAddress(contact))); return request;
    }
    /** 设备 Contact 可能是现场内网地址；对话内信令仍发往本次认证的实际对端，不信任自报路由。 */
    private void routeDeviceDialog(Request request, Registration registration) throws Exception {
        SipURI uri = (SipURI) request.getRequestURI().clone();
        uri.setHost(registration.source.host());
        uri.setPort(registration.source.port());
        uri.setTransportParam(registration.source.transport());
        request.setRequestURI(uri);
        request.removeHeader(RouteHeader.NAME);
    }
    /**
     * 回放控制：在已建立的媒体对话内发 INFO，报文体为 MANSRTSP。
     *
     * <p>暂停、恢复、拖动、倍速都是对同一路回放流的控制，必须走该会话的对话，不能另起事务，
     * 否则设备无法把控制关联到正在播放的那一路。
     */
    private void playbackControl(Pending task) throws Exception {
        VideoSipCommand command = task.command;
        if (command.getSessionId() == null) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_PLAYBACK_CONTROL_MESSAGE);
        ActiveDialog dialog = dialogs.get(command.getSessionId());
        if (dialog == null) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_PLAYBACK_CONTROL_MESSAGE_2);
        if (!dialog.pending().registration.device.getDeviceId().equals(command.getDeviceId())
                || !dialog.pending().registration.device.getTenantId().equals(command.getTenantId()))
            throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_PLAYBACK_CONTROL_MESSAGE_3);
        String action = command.getPlaybackAction() == null ? "" : command.getPlaybackAction().toUpperCase(Locale.ROOT);
        long cseq = sequence.incrementAndGet() % 1000000L;
        String body = switch (action) {
            case "PAUSE" -> "PAUSE MANSRTSP/1.0\r\nCSeq: " + cseq + "\r\nPauseTime: now\r\n\r\n";
            case "RESUME" -> "PLAY MANSRTSP/1.0\r\nCSeq: " + cseq + "\r\nRange: npt=now-\r\n\r\n";
            case "SEEK" -> "PLAY MANSRTSP/1.0\r\nCSeq: " + cseq + "\r\nRange: npt=" + seconds(command.getPlaybackValue()) + "-\r\n\r\n";
            case "SPEED" -> "PLAY MANSRTSP/1.0\r\nCSeq: " + cseq + "\r\nScale: " + scale(command.getPlaybackValue()) + "\r\n\r\n";
            default -> throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_PLAYBACK_CONTROL_MESSAGE_4);
        };
        Request info = dialog.dialog().createRequest(Request.INFO);
        routeDeviceDialog(info, task.registration);
        info.setContent(body.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                headers.createContentTypeHeader("Application", "MANSRTSP"));
        ClientTransaction transaction = providers.get(task.registration.source.transport()).getNewClientTransaction(info);
        task.transaction = transaction; transaction.setApplicationData(task); pending.put(callId(info) + ":INFO", task);
        dialog.dialog().sendRequest(transaction);
    }

    /** 拖动目标：相对录像起点的秒数，非负整数。 */
    private static long seconds(String value) {
        if (value == null || !value.matches("[0-9]{1,9}")) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SECONDS_MESSAGE);
        return Long.parseLong(value);
    }

    /** 倍速：正数，最多一位小数，上限 16 倍。 */
    private static String scale(String value) {
        if (value == null || !value.matches("[0-9]{1,2}(\\.[0-9])?")) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SCALE_MESSAGE);
        double parsed = Double.parseDouble(value);
        if (parsed <= 0 || parsed > 16) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SCALE_MESSAGE_2);
        return value;
    }

    private String sdp(VideoSipCommand command) {
        if (command.getRtpHost() == null || !command.getRtpHost().matches("[A-Za-z0-9.:-]+") || command.getRtpPort() == null || command.getRtpPort() < 1 || command.getRtpPort() > 65535
                || command.getSsrc() == null || !command.getSsrc().matches("[0-9]{10}")) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SDP_MESSAGE);
        String identification = command.getStreamIdentification();
        if (identification != null && (command.getType() != VideoSipCommand.Type.INVITE
                || !com.mlr.module.iot.core.video.VideoStreamIdentification.isSdpAttribute(identification)))
            throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SDP_MESSAGE_2);
        boolean download = command.getType() == VideoSipCommand.Type.DOWNLOAD;
        boolean playback = command.getType() == VideoSipCommand.Type.PLAYBACK || download;
        // 对讲是双向音频：会话名 Talk，媒体方向 sendrecv，负载按 PCMA 协商。
        boolean talk = command.getType() == VideoSipCommand.Type.TALK;
        String mode = command.getStreamMode() == null ? "UDP" : command.getStreamMode();
        if (!Set.of("UDP", "TCP-PASSIVE", "TCP-ACTIVE").contains(mode)) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SDP_MESSAGE_3);
        String start = "0", end = "0";
        if (playback) {
            LocalDateTime from = LocalDateTime.parse(command.getStartTime()), to = LocalDateTime.parse(command.getEndTime());
            if (!to.isAfter(from)) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SDP_MESSAGE_4);
            start = String.valueOf(from.atZone(ZoneId.of(config.getTimeZone())).toEpochSecond()); end = String.valueOf(to.atZone(ZoneId.of(config.getTimeZone())).toEpochSecond());
        }
        // 下载与回放共用时间区间；下载额外带倍速，设备据此加速发送。
        int speed = command.getDownloadSpeed() == null ? 1 : command.getDownloadSpeed();
        if (download && (speed < 1 || speed > 16)) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_SDP_MESSAGE_5);
        if (talk)
            return "v=0\r\no=" + config.getServerId() + " 0 0 IN IP4 " + command.getRtpHost()
                    + "\r\ns=Talk\r\nu=" + command.getChannelGbId() + ":0\r\nc=IN IP4 " + command.getRtpHost()
                    + "\r\nt=0 0\r\nm=audio " + command.getRtpPort() + " "
                    + ("UDP".equals(mode) ? "RTP/AVP" : "TCP/RTP/AVP")
                    + " 8\r\na=sendrecv\r\na=rtpmap:8 PCMA/8000\r\n"
                    + ("UDP".equals(mode) ? "" : "a=setup:" + ("TCP-ACTIVE".equals(mode) ? "active" : "passive") + "\r\na=connection:new\r\n")
                    + "y=" + command.getSsrc() + "\r\n";
        return "v=0\r\no=" + config.getServerId() + " 0 0 IN IP4 " + command.getRtpHost()
                + "\r\ns=" + (download ? "Download" : playback ? "Playback" : "Play")
                + "\r\nu=" + command.getChannelGbId() + ":0\r\nc=IN IP4 " + command.getRtpHost() + "\r\nt=" + start + " " + end
                + "\r\nm=video " + command.getRtpPort() + " " + ("UDP".equals(mode) ? "RTP/AVP" : "TCP/RTP/AVP") + " 96\r\na=recvonly\r\na=rtpmap:96 PS/90000\r\n"
                + ("UDP".equals(mode) ? "" : "a=setup:" + ("TCP-ACTIVE".equals(mode) ? "active" : "passive") + "\r\na=connection:new\r\n")
                + (download ? "a=downloadspeed:" + speed + "\r\n" : "")
                + (identification == null ? "" : "a=" + identification + "\r\n") + "y=" + command.getSsrc() + "\r\n";
    }
    private static String time(String value) { return LocalDateTime.parse(value).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")); }
    private static String ptz(String value) {
        if (value == null || !value.matches("(?i)[0-9a-f]{16}")) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_PTZ_MESSAGE);
        byte[] data = HexFormat.of().parseHex(value); int sum = 0; for (int i = 0; i < 7; i++) sum += data[i] & 255;
        if ((data[0] & 255) != 0xA5 || (sum & 255) != (data[7] & 255)) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_PTZ_MESSAGE_2);
        return value.toUpperCase(Locale.ROOT);
    }
    private void terminate(Pending stop) throws Exception {
        if (stop.command.getSessionId() == null) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_PLAYBACK_CONTROL_MESSAGE);
        ActiveDialog dialog = dialogs.get(stop.command.getSessionId());
        if (dialog != null) {
            if (!dialog.pending().registration.device.getDeviceId().equals(stop.command.getDeviceId())
                    || !dialog.pending().registration.device.getTenantId().equals(stop.command.getTenantId())) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_PLAYBACK_CONTROL_MESSAGE_3);
            Request bye = dialog.dialog().createRequest(Request.BYE);
            routeDeviceDialog(bye, stop.registration);
            ClientTransaction transaction = providers.get(stop.registration.source.transport()).getNewClientTransaction(bye);
            stop.transaction = transaction; transaction.setApplicationData(stop); pending.put(callId(bye) + ":BYE", stop); dialog.dialog().sendRequest(transaction); return;
        }
        Pending inviting = pending.values().stream().filter(value -> Objects.equals(value.command.getSessionId(), stop.command.getSessionId())
                && (value.command.getType() == VideoSipCommand.Type.INVITE || value.command.getType() == VideoSipCommand.Type.PLAYBACK)
                && Objects.equals(value.command.getDeviceId(), stop.command.getDeviceId()) && Objects.equals(value.command.getTenantId(), stop.command.getTenantId())).findFirst().orElse(null);
        if (inviting == null) {
            // 对话已不在（设备先挂断、网关重启或早已收尾）：挂断目标已达成，回报结束；抛错会让命令不被确认、被无限重发
            safeEvent(event(stop, VideoGatewayEvent.Type.SESSION_ENDED).setReason("对话已结束"));
            return;
        }
        requestCancellation(inviting);
    }

    /** 同一 INVITE 的停止、超时和关机共享一个 CANCEL 事务；临时响应到达前仅保留停止意图。 */
    private void requestCancellation(Pending task) throws Exception {
        synchronized (task) {
            task.cancelled = true;
            if (!task.provisionalReceived || task.finalReceived || task.cancelCreated) {
                return;
            }
            ClientTransaction cancel = providers.get(task.registration.source.transport())
                    .getNewClientTransaction(task.transaction.createCancel());
            task.cancelCreated = true;
            cancel.sendRequest();
        }
    }
    @Override public void processResponse(ResponseEvent responseEvent) {
        if (closed) return;
        try { if (platforms != null && platforms.handleResponse(responseEvent)) return; }
        catch (Exception ex) { log.warn("[processResponse][级联响应处理失败]"); return; }
        Response response = responseEvent.getResponse(); ClientTransaction transaction = responseEvent.getClientTransaction();
        Pending task = transaction != null && transaction.getApplicationData() instanceof Pending value ? value : pending.get(callId(response));
        if (task == null || cseq(response) != cseq(task.transaction.getRequest())) return;
        if (!(responseEvent instanceof ResponseEventExt remote) || !task.registration.source.host().equals(remote.getRemoteIpAddress())
                || task.registration.source.port() != remote.getRemotePort()) return;
        int status = response.getStatusCode();
        String method = ((CSeqHeader) response.getHeader(CSeqHeader.NAME)).getMethod();
        if (!method.equals(task.transaction.getRequest().getMethod())) return;
        try {
            if (Request.INVITE.equals(method)) {
                log.info("[invite][会话{} 收到设备响应 {}]", task.command.getSessionId(), status);
                synchronized (task) {
                    if (status < 200) {
                        task.provisionalReceived = true;
                        if (task.cancelled) {
                            requestCancellation(task);
                        }
                    } else {
                        task.finalReceived = true;
                    }
                }
            }
            if (status < 200) {
                return;
            }
            if (Request.INVITE.equals(method) && status < 300) {
                Dialog dialog = responseEvent.getDialog(); if (dialog == null) throw new IllegalStateException(ErrorCodeConstants.GB_SIP_ENGINE_PROCESS_RESPONSE_MESSAGE);
                Request ack = dialog.createAck(cseq(response));
                routeDeviceDialog(ack, task.registration);
                dialog.sendAck(ack);
                ActiveDialog active = new ActiveDialog(dialog, task);
                boolean first = dialogs.putIfAbsent(task.command.getSessionId(), active) == null;
                if (task.cancelled) {
                    Pending stop = new Pending(new VideoSipCommand().setType(VideoSipCommand.Type.BYE).setRequestId(UUID.randomUUID().toString())
                            .setSessionId(task.command.getSessionId()).setDeviceId(task.command.getDeviceId()).setTenantId(task.command.getTenantId()), task.registration,
                            System.currentTimeMillis() + config.getCommandTimeoutSeconds() * 1000L, task.sn);
                    if (first) terminate(stop);
                } else if (first) {
                    VideoGatewayEvent result = event(task, VideoGatewayEvent.Type.SIP_ACCEPTED).setStatusCode(status);
                    // 对讲要把音频发回设备，无论什么传输方式都必须拿到设备的收流地址。
                    readAnswer(response, task, result,
                            "TCP-ACTIVE".equals(task.command.getStreamMode())
                                    || task.command.getType() == VideoSipCommand.Type.TALK);
                    backend.event(result);
                }
                return;
            }
            if (Request.BYE.equals(method) && status < 300) {
                ActiveDialog removed = dialogs.remove(task.command.getSessionId()); if (removed != null) remove(removed.pending());
                backend.event(event(task, VideoGatewayEvent.Type.SESSION_ENDED).setStatusCode(status)); remove(task); return;
            }
            if (Request.SUBSCRIBE.equals(method) && status < 300) {
                ExpiresHeader expires = (ExpiresHeader) response.getHeader(ExpiresHeader.NAME);
                int seconds = expires == null ? Objects.requireNonNullElse(task.command.getExpires(), 3600)
                        : expires.getExpires();
                var key = new SubscriptionKey(task.command.getGbDeviceId(), task.command.getType());
                if (seconds <= 0) subscriptions.remove(key);
                else if (responseEvent.getDialog() != null) {
                    subscriptions.put(key, new SubscriptionDialog(responseEvent.getDialog(),
                            System.currentTimeMillis() + seconds * 1000L));
                }
                backend.event(event(task, VideoGatewayEvent.Type.SUBSCRIBE_RESULT).setStatusCode(status)
                        .setExpires(seconds));
                remove(task); return;
            }
            if (status >= 300) { backend.event(event(task, task.cancelled ? VideoGatewayEvent.Type.SESSION_ENDED : VideoGatewayEvent.Type.SIP_FAILED).setStatusCode(status).setReason(com.mlr.module.iot.gateway.constants.ErrorCodeConstants.GB_SIP_ENGINE_PROCESS_RESPONSE_MESSAGE_2)); remove(task); return; }
            // MESSAGE 200 仅说明收件成功，目录和录像仍等待设备/SN 匹配的 XML。
            if (task.command.getType() == VideoSipCommand.Type.PTZ) backend.event(event(task, VideoGatewayEvent.Type.SIP_ACCEPTED).setStatusCode(status));
            pending.remove(callId(response), task);
        } catch (Exception ex) {
            safeEvent(event(task, VideoGatewayEvent.Type.SIP_FAILED).setReason(com.mlr.module.iot.gateway.constants.ErrorCodeConstants.GB_SIP_ENGINE_PROCESS_RESPONSE_MESSAGE_3));
            if (Request.INVITE.equals(method) && dialogs.containsKey(task.command.getSessionId())) {
                try { terminate(new Pending(new VideoSipCommand().setType(VideoSipCommand.Type.BYE).setRequestId(UUID.randomUUID().toString())
                        .setSessionId(task.command.getSessionId()).setDeviceId(task.command.getDeviceId()).setTenantId(task.command.getTenantId()), task.registration,
                        System.currentTimeMillis() + config.getCommandTimeoutSeconds() * 1000L, task.sn)); }
                catch (Exception ignored) { log.warn("[processResponse][异常对话清理失败]"); }
            }
        }
    }
    /**
     * 解析设备应答 SDP。
     *
     * <p>始终取 y= 行的 SSRC：设备可以不使用平台下发的 SSRC，业务端要据此校正收流过滤，否则收不到流。
     * TCP 主动模式还要取设备的媒体地址与端口，且必须与认证来源地址一致，避免被指向第三方地址。
     */
    private void readAnswer(Response response, Pending task, VideoGatewayEvent result, boolean needEndpoint) {
        byte[] raw = response.getRawContent();
        if (raw == null || raw.length == 0) {
            if (needEndpoint) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_READ_ANSWER_MESSAGE);
            return;
        }
        if (raw.length > 16384) throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_READ_ANSWER_MESSAGE);
        String sdp = new String(raw, java.nio.charset.StandardCharsets.UTF_8);
        String host = null; Integer port = null; String ssrc = null;
        for (String line : sdp.split("\r?\n")) {
            if (line.startsWith("c=IN IP4 ")) host = line.substring(9).trim();
            if (line.startsWith("m=video ") || line.startsWith("m=audio "))
                port = Integer.valueOf(line.split(" +")[1]);
            if (line.startsWith("y=")) ssrc = line.substring(2).trim();
        }
        if (ssrc != null && ssrc.matches("[0-9]{1,10}")) result.setSsrc(ssrc);
        if (!needEndpoint) return;
        if (!task.registration.source.host().equals(host) || port == null || port < 1 || port > 65535)
            throw new IllegalArgumentException(ErrorCodeConstants.GB_SIP_ENGINE_READ_ANSWER_MESSAGE_2);
        result.setRtpHost(host).setRtpPort(port);
    }
    private void remove(Pending task) {
        if (task.transaction != null) { pending.remove(callId(task.transaction.getRequest()), task); pending.remove(callId(task.transaction.getRequest()) + ":BYE", task); }
        queries.remove(task.registration.device.getGbDeviceId() + ":" + task.sn, task);
    }
    private void timeout(Pending task) {
        boolean invite = task.command.getType() == VideoSipCommand.Type.INVITE || task.command.getType() == VideoSipCommand.Type.PLAYBACK;
        if (invite) {
            synchronized (task) {
                if (task.retireAt != 0) return;
                task.cancelled = true; task.retireAt = System.currentTimeMillis() + 64000;
                try { requestCancellation(task); }
                catch (Exception ignored) { log.debug("[timeout][INVITE 取消暂不可发送，保留迟到响应关联]"); }
            }
        } else remove(task);
        safeEvent(event(task, VideoGatewayEvent.Type.SIP_FAILED).setReason("设备信令响应超时"));
    }
    private void safeEvent(VideoGatewayEvent event) {
        try { backend.event(event); } catch (Exception ex) { log.warn("[safeEvent][视频事件同步失败，类型{}]", event.getType()); }
    }
    private void expire() {
        if (closed) return;
        try {
            long now = System.currentTimeMillis(); challenges.entrySet().removeIf(entry -> entry.getValue().expiresAt < now);
        for (Map.Entry<String, DeviceInvite> entry : new ArrayList<>(deviceInvites.entrySet())) {
            DeviceInvite invite = entry.getValue();
            if (invite.dialog != null || invite.deadline >= now) continue;
            deviceInvites.remove(entry.getKey(), invite);
            try {
                invite.transaction.sendResponse(messages.createResponse(408, invite.transaction.getRequest()));
            } catch (Exception ex) { log.debug("[expire][设备点播超时应答失败]"); }
        }
            acceptedCommands.entrySet().removeIf(entry -> entry.getValue() < now - 600000);
            for (Registration registration : registrations.values()) {
                long heartbeatDeadline = registration.lastSeen + heartbeatWindow(registration.device);
                if (registration.expiresAt >= now && heartbeatDeadline >= now) continue;
                if (registrations.remove(registration.device.getGbDeviceId(), registration)) {
                    // SIP 登记到期和心跳超时是两种原因，按最先达到的截止时间上报。
                    var type = heartbeatDeadline < registration.expiresAt
                            ? VideoGatewayEvent.Type.HEARTBEAT_TIMEOUT : VideoGatewayEvent.Type.OFFLINE;
                    safeEvent(event(registration, type));
                }
            }
            subscriptions.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now
                    || !registrations.containsKey(entry.getKey().device()));
            if (platforms != null) platforms.expire();
            Set<Pending> all = new HashSet<>(pending.values()); all.addAll(queries.values());
            for (Pending task : all) if (task.deadline < now && (task.command.getType() == VideoSipCommand.Type.BYE || !dialogs.containsKey(task.command.getSessionId() == null ? "" : task.command.getSessionId()))) {
                if (task.retireAt > 0) { if (task.retireAt < now) remove(task); }
                else if (task.total != null && task.seen.size() == task.total) remove(task);
                else timeout(task);
            }
        } catch (RuntimeException ex) { log.warn("[expire][信令状态清理失败]"); }
    }

    private static long heartbeatWindow(VideoDeviceCredentials device) {
        Integer interval = device.getHeartbeatInterval();
        Integer count = device.getHeartbeatCount();
        return Math.max(1, interval == null ? 60 : interval) * (long) Math.max(1, count == null ? 3 : count) * 1000L;
    }
    @Override public void processTimeout(TimeoutEvent event) {
        if (!event.isServerTransaction() && event.getClientTransaction() != null && event.getClientTransaction().getApplicationData() instanceof Pending task) {
            timeout(task);
        }
    }
    @Override public void processIOException(IOExceptionEvent event) { log.warn("[processIOException][SIP 传输连接异常]"); }
    @Override public void processTransactionTerminated(TransactionTerminatedEvent event) { }
    @Override public void processDialogTerminated(DialogTerminatedEvent event) {
        for (ActiveDialog active : dialogs.values()) if (active.dialog().getDialogId().equals(event.getDialog().getDialogId()))
            if (dialogs.remove(active.pending().command.getSessionId(), active)) { remove(active.pending()); safeEvent(event(active.pending(), VideoGatewayEvent.Type.SESSION_ENDED)); }
    }
    @Override public synchronized void close() {
        if (!closed) {
            for (Pending task : pending.values()) {
                if ((task.command.getType() == VideoSipCommand.Type.INVITE || task.command.getType() == VideoSipCommand.Type.PLAYBACK)
                        && !dialogs.containsKey(task.command.getSessionId())) {
                    try { requestCancellation(task); }
                    catch (Exception ignored) { log.debug("[close][未建立会话的 CANCEL 发送失败]"); }
                }
            }
            for (ActiveDialog active : dialogs.values()) {
                try {
                    Request bye = active.dialog().createRequest(Request.BYE);
                    routeDeviceDialog(bye, active.pending().registration);
                    active.dialog().sendRequest(providers.get(active.pending().registration.source.transport()).getNewClientTransaction(bye));
                } catch (Exception ignored) { log.debug("[close][设备对话终止发送失败]"); }
                safeEvent(event(active.pending(), VideoGatewayEvent.Type.SESSION_ENDED).setReason("网关关闭"));
            }
            for (Registration registration : registrations.values()) safeEvent(event(registration, VideoGatewayEvent.Type.OFFLINE).setReason("网关关闭"));
        }
        closed = true; if (platforms != null) platforms.close();
        if (scheduler != null) scheduler.shutdownNow();
        if (stack != null) { stack.stop(); stack = null; }
        providers.clear(); registrations.clear(); challenges.clear(); pending.clear(); queries.clear(); dialogs.clear(); subscriptions.clear(); deviceInvites.clear(); ptzVersions.clear(); acceptedCommands.clear();
    }

    /**
     * 注册成功应答里的校时字段。
     *
     * <p>GB/T 28181 规定 Date 用本地时间 {@code yyyy-MM-dd'T'HH:mm:ss.SSS}，不是 SIP 默认的 RFC 1123 格式；
     * 海康等设备收到不带（或格式不对）的应答会判注册失败并立即注销（dev 实机 DS-2CD1245-LA 复现）。
     */
    private static final class GbSipDate extends gov.nist.javax.sip.header.SIPDate {
        private static final java.time.format.DateTimeFormatter FORMAT =
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
        GbSipDate(long millis) { super(millis); }
        @Override public StringBuilder encode(StringBuilder buffer) {
            // 父类已保存完整时刻，复用其状态，避免额外字段与继承的等值比较不一致。
            return buffer.append(FORMAT.format(getJavaCal().toInstant().atZone(java.time.ZoneId.systemDefault())));
        }
    }
}
