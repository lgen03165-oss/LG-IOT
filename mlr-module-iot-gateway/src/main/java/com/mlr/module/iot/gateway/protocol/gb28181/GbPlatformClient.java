package com.mlr.module.iot.gateway.protocol.gb28181;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import com.mlr.module.iot.core.video.VideoPlatformCommand;
import com.mlr.module.iot.core.video.VideoPlatformDigest;
import com.mlr.module.iot.core.video.VideoPlatformEvent;

import gov.nist.javax.sip.RequestEventExt;

import lombok.extern.slf4j.Slf4j;

import javax.sip.*;
import javax.sip.address.Address;
import javax.sip.address.AddressFactory;
import javax.sip.address.SipURI;
import javax.sip.header.*;
import javax.sip.message.MessageFactory;
import javax.sip.message.Request;
import javax.sip.message.Response;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 国标级联客户端：本平台作为下级向上级平台注册、保活、上报目录，并处理上级发来的请求。
 *
 * <p>与设备接入的区别在方向：设备是对端注册到本平台，上级平台是本平台注册上去。两者复用同一个 SIP 协议栈与端口，
 * 按报文中的对端编码区分归属。注册密码不在网关保存，摘要由服务端计算后回传。
 */
@Slf4j
public final class GbPlatformClient {

    /** 上级请求的暂存期限，超过即丢弃，避免服务端不应答时无限堆积。 */
    private static final long PENDING_REQUEST_MILLIS = 60000;

    private final Gb28181Properties config;
    private final VideoSipBackend backend;
    private final AddressFactory addresses;
    private final HeaderFactory headers;
    private final MessageFactory messages;
    private final Map<String, SipProvider> providers;
    private final AtomicLong sequence;

    /** 按上级平台国标编码登记的会话，用于识别来源与续发请求。 */
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    /** 已发出、等待上级响应的请求。 */
    private final Map<String, Outgoing> outgoing = new ConcurrentHashMap<>();
    /** 上级发来的、等待服务端应答的请求。 */
    private final Map<String, Incoming> incoming = new ConcurrentHashMap<>();

    GbPlatformClient(
            Gb28181Properties config,
            VideoSipBackend backend,
            AddressFactory addresses,
            HeaderFactory headers,
            MessageFactory messages,
            Map<String, SipProvider> providers,
            AtomicLong sequence) {
        this.config = config;
        this.backend = backend;
        this.addresses = addresses;
        this.headers = headers;
        this.messages = messages;
        this.providers = providers;
        this.sequence = sequence;
    }

    /** 一个上级平台的级联会话状态。 */
    private static final class Session {
        final Long platformId;
        final Long tenantId;
        final String serverGbId;
        final String serverGbDomain;
        final String serverHost;
        final int serverPort;
        final String transport;
        final String localGbId;
        final String charset;
        volatile String registerCallId;
        volatile String registerFromTag;
        /** 已应答的点播：上级请求标识 → SIP 对话，按路结束时用。 */
        final Map<String, Dialog> mediaDialogs = new ConcurrentHashMap<>();
        /** 会话标识 → 上级请求标识，把上级的 BYE、CANCEL 归位到具体那一路。 */
        final Map<String, String> callInvites = new ConcurrentHashMap<>();

        Session(VideoPlatformCommand command) {
            platformId = command.getPlatformId();
            tenantId = command.getTenantId();
            serverGbId = command.getServerGbId();
            serverGbDomain =
                    command.getServerGbDomain() == null || command.getServerGbDomain().isBlank()
                            ? command.getServerGbId().substring(0, 10)
                            : command.getServerGbDomain();
            serverHost = command.getServerHost();
            serverPort = command.getServerPort();
            transport = "TCP".equalsIgnoreCase(command.getTransport()) ? "TCP" : "UDP";
            localGbId = command.getLocalGbId();
            charset = command.getCharset() == null ? "GB2312" : command.getCharset();
        }
    }

    /** 已发出的请求：保留原命令，收到 401 时用同一上下文重发。 */
    private record Outgoing(VideoPlatformCommand command, Session session, long deadline, boolean retried) {}

    /** 上级发来的请求：保留服务端事务，等服务端给出应答再回复。 */
    private record Incoming(
            ServerTransaction transaction, Session session, String callId, long deadline) {}

    /** 处理服务端下发的级联命令。 */
    synchronized void command(VideoPlatformCommand command) throws Exception {
        if (command == null || command.getType() == null || command.getServerGbId() == null)
            throw new IllegalArgumentException(ErrorCodeConstants.GB_PLATFORM_CLIENT_COMMAND_MESSAGE);
        Session session =
                switch (command.getType()) {
                    case REGISTER, UNREGISTER, KEEPALIVE, MESSAGE -> sessions.compute(
                            command.getServerGbId(),
                            (key, existing) ->
                                    existing != null && Objects.equals(existing.platformId, command.getPlatformId())
                                            ? existing
                                            : new Session(command));
                    default -> sessions.get(command.getServerGbId());
                };
        if (session == null) throw new IllegalArgumentException(ErrorCodeConstants.GB_PLATFORM_CLIENT_COMMAND_MESSAGE_2);
        switch (command.getType()) {
            case REGISTER -> register(session, command, null);
            case UNREGISTER -> register(session, command, null);
            case KEEPALIVE -> sendMessage(session, command, keepaliveBody(session));
            case MESSAGE -> sendMessage(session, command, command.getBody());
            case INVITE_ANSWER -> answer(command);
            case BYE -> bye(session, command);
        }
    }

    /** 向上级注册或注销；带挑战时按服务端计算的摘要重发。 */
    private void register(Session session, VideoPlatformCommand command, WWWAuthenticateHeader challenge)
            throws Exception {
        int expires = command.getType() == VideoPlatformCommand.Type.UNREGISTER
                ? 0
                : command.getExpires() == null ? 3600 : command.getExpires();
        String callId = session.registerCallId == null || challenge == null
                ? providers.get(session.transport).getNewCallId().getCallId()
                : session.registerCallId;
        String fromTag = challenge == null || session.registerFromTag == null
                ? UUID.randomUUID().toString()
                : session.registerFromTag;
        session.registerCallId = callId;
        session.registerFromTag = fromTag;
        SipURI requestUri = addresses.createSipURI(session.serverGbId, session.serverHost + ":" + session.serverPort);
        Request request = buildRequest(session, Request.REGISTER, requestUri, callId, fromTag, null);
        request.setExpires(headers.createExpiresHeader(expires));
        SipURI contact = addresses.createSipURI(session.localGbId, config.getAdvertisedAddress());
        contact.setPort(config.getPort());
        contact.setTransportParam(session.transport);
        request.setHeader(headers.createContactHeader(addresses.createAddress(contact)));
        if (challenge != null) {
            VideoPlatformDigest digest = new VideoPlatformDigest();
            digest.setGatewayId(config.getGatewayId());
            digest.setPlatformId(session.platformId);
            digest.setRealm(challenge.getRealm());
            digest.setNonce(challenge.getNonce());
            digest.setQop(challenge.getQop());
            digest.setMethod(Request.REGISTER);
            digest.setUri(requestUri.toString());
            digest.setAlgorithm("MD5");
            if (challenge.getQop() != null) {
                digest.setNc("00000001");
                digest.setCnonce(UUID.randomUUID().toString().replace("-", ""));
            }
            VideoPlatformDigest computed = backend.platformDigest(digest);
            if (computed == null || computed.getResponse() == null)
                throw new IllegalStateException(ErrorCodeConstants.GB_PLATFORM_CLIENT_REGISTER_MESSAGE);
            AuthorizationHeader authorization = headers.createAuthorizationHeader("Digest");
            authorization.setUsername(computed.getUsername());
            authorization.setRealm(challenge.getRealm());
            authorization.setNonce(challenge.getNonce());
            authorization.setURI(requestUri);
            authorization.setResponse(computed.getResponse());
            authorization.setAlgorithm("MD5");
            if (challenge.getQop() != null) {
                authorization.setQop(challenge.getQop());
                authorization.setNonceCount(1);
                authorization.setCNonce(digest.getCnonce());
            }
            request.setHeader(authorization);
        }
        send(session, command, request, challenge != null);
    }

    /** 发送 MESSAGE 报文（保活、目录应答、目录通知、告警上报等）。 */
    private void sendMessage(Session session, VideoPlatformCommand command, String body) throws Exception {
        if (body == null || body.isBlank()) throw new IllegalArgumentException(ErrorCodeConstants.GB_PLATFORM_CLIENT_SEND_MESSAGE_MESSAGE);
        SipURI requestUri = addresses.createSipURI(session.serverGbId, session.serverHost + ":" + session.serverPort);
        Request request =
                buildRequest(
                        session,
                        Request.MESSAGE,
                        requestUri,
                        providers.get(session.transport).getNewCallId().getCallId(),
                        UUID.randomUUID().toString(),
                        null);
        Charset charset = Charset.forName(session.charset);
        String content = body.replace("encoding=\"UTF-8\"", "encoding=\"" + charset.name() + "\"");
        request.setContent(
                content.getBytes(charset), headers.createContentTypeHeader("Application", "MANSCDP+xml"));
        send(session, command, request, false);
    }

    /** 应答上级的点播请求：200 带 SDP，或按服务端判定的失败码拒绝。 */
    private void answer(VideoPlatformCommand command) throws Exception {
        Incoming pending = command.getInviteId() == null ? null : incoming.remove(command.getInviteId());
        if (pending == null) throw new IllegalArgumentException(ErrorCodeConstants.GB_PLATFORM_CLIENT_ANSWER_MESSAGE);
        int status = command.getStatusCode() == null ? 200 : command.getStatusCode();
        Response response = messages.createResponse(status, pending.transaction().getRequest());
        ToHeader to = (ToHeader) response.getHeader(ToHeader.NAME);
        if (to.getTag() == null) to.setTag(UUID.randomUUID().toString());
        if (status < 300 && command.getSdp() != null) {
            SipURI contact = addresses.createSipURI(pending.session().localGbId, config.getAdvertisedAddress());
            contact.setPort(config.getPort());
            response.setHeader(headers.createContactHeader(addresses.createAddress(contact)));
            response.setContent(
                    command.getSdp().getBytes(StandardCharsets.UTF_8),
                    headers.createContentTypeHeader("application", "sdp"));
        }
        pending.transaction().sendResponse(response);
        if (status < 300)
            pending.session().mediaDialogs.put(command.getInviteId(), pending.transaction().getDialog());
        else pending.session().callInvites.remove(pending.callId());
    }

    /** 主动结束向上级的某一路推流；上级请求标识决定结束哪一路。 */
    private void bye(Session session, VideoPlatformCommand command) throws Exception {
        Dialog dialog =
                command.getInviteId() == null ? null : session.mediaDialogs.remove(command.getInviteId());
        if (dialog == null) throw new IllegalArgumentException(ErrorCodeConstants.GB_PLATFORM_CLIENT_BYE_MESSAGE);
        session.callInvites.values().remove(command.getInviteId());
        Request request = dialog.createRequest(Request.BYE);
        ClientTransaction transaction = providers.get(session.transport).getNewClientTransaction(request);
        outgoing.put(
                callId(request),
                new Outgoing(command, session, System.currentTimeMillis() + PENDING_REQUEST_MILLIS, false));
        dialog.sendRequest(transaction);
    }

    private Request buildRequest(
            Session session, String method, SipURI requestUri, String callId, String fromTag, String toTag)
            throws Exception {
        Address from =
                addresses.createAddress(addresses.createSipURI(session.localGbId, session.serverGbDomain));
        Address to =
                addresses.createAddress(addresses.createSipURI(session.serverGbId, session.serverGbDomain));
        ViaHeader via =
                headers.createViaHeader(
                        config.getAdvertisedAddress(), config.getPort(), session.transport, null);
        via.setRPort();
        return messages.createRequest(
                requestUri,
                method,
                headers.createCallIdHeader(callId),
                headers.createCSeqHeader(sequence.incrementAndGet(), method),
                headers.createFromHeader(from, fromTag),
                headers.createToHeader(to, toTag),
                new ArrayList<>(List.of(via)),
                headers.createMaxForwardsHeader(70));
    }

    private void send(Session session, VideoPlatformCommand command, Request request, boolean retried)
            throws Exception {
        ClientTransaction transaction = providers.get(session.transport).getNewClientTransaction(request);
        Outgoing pending =
                new Outgoing(command, session, System.currentTimeMillis() + PENDING_REQUEST_MILLIS, retried);
        transaction.setApplicationData(pending);
        outgoing.put(callId(request), pending);
        transaction.sendRequest();
    }

    /** 是否是已登记上级平台发来的请求。 */
    boolean handles(String peerGbId) {
        return peerGbId != null && sessions.containsKey(peerGbId);
    }

    /**
     * 处理上级平台发来的请求。
     *
     * <p>点播、订阅、回放控制这类需要业务判断的请求先暂存事务，等服务端给出应答再回复；
     * 查询与控制类请求先回 200，再把内容交给服务端异步处理。
     */
    void handleRequest(RequestEvent event, String peerGbId, ServerTransaction transaction) throws Exception {
        Session session = sessions.get(peerGbId);
        Request request = event.getRequest();
        if (session == null) {
            if (transaction != null) transaction.sendResponse(messages.createResponse(403, request));
            return;
        }
        // ACK 不是事务型请求，没有可回复的服务端事务；其余方法必须有事务才能应答。
        if (transaction == null && !Request.ACK.equals(request.getMethod())) return;
        switch (request.getMethod()) {
            case Request.INVITE -> {
                String inviteId = UUID.randomUUID().toString();
                incoming.put(
                        inviteId,
                        new Incoming(
                                transaction,
                                session,
                                callId(request),
                                System.currentTimeMillis() + PENDING_REQUEST_MILLIS));
                session.callInvites.put(callId(request), inviteId);
                transaction.sendResponse(messages.createResponse(100, request));
                VideoPlatformEvent value = event(session, VideoPlatformEvent.Type.INVITE).setInviteId(inviteId);
                readInviteTarget(request, value);
                backend.platformEvent(value);
            }
            case Request.ACK -> backend.platformEvent(event(session, VideoPlatformEvent.Type.ACK));
            case Request.BYE -> {
                transaction.sendResponse(messages.createResponse(200, request));
                // 只结束上级指名的那一路，其余通道的推流不受影响。
                String inviteId = session.callInvites.remove(callId(request));
                if (inviteId != null) session.mediaDialogs.remove(inviteId);
                backend.platformEvent(
                        event(session, VideoPlatformEvent.Type.BYE).setInviteId(inviteId));
            }
            case Request.CANCEL -> {
                transaction.sendResponse(messages.createResponse(200, request));
                // 上级在应答前取消：先给原点播事务回 487，再告诉服务端撤销这一路。
                String inviteId = session.callInvites.remove(callId(request));
                Incoming pending = inviteId == null ? null : incoming.remove(inviteId);
                if (pending != null)
                    pending.transaction()
                            .sendResponse(messages.createResponse(487, pending.transaction().getRequest()));
                backend.platformEvent(
                        event(session, VideoPlatformEvent.Type.CANCEL).setInviteId(inviteId));
            }
            case Request.SUBSCRIBE -> {
                Response response = messages.createResponse(200, request);
                ExpiresHeader expires = (ExpiresHeader) request.getHeader(ExpiresHeader.NAME);
                if (expires != null) response.setExpires(expires);
                transaction.sendResponse(response);
                VideoPlatformEvent value = event(session, VideoPlatformEvent.Type.SUBSCRIBE);
                value.setExpires(expires == null ? null : expires.getExpires());
                EventHeader header = (EventHeader) request.getHeader(EventHeader.NAME);
                value.setCmdType(header == null ? null : header.getEventType());
                fillXml(request, value);
                backend.platformEvent(value);
            }
            case Request.INFO -> {
                transaction.sendResponse(messages.createResponse(200, request));
                VideoPlatformEvent value = event(session, VideoPlatformEvent.Type.INFO);
                byte[] raw = request.getRawContent();
                if (raw != null && raw.length <= config.getMaxXmlBytes())
                    value.setPayload(Map.of("body", new String(raw, StandardCharsets.UTF_8)));
                backend.platformEvent(value);
            }
            case Request.MESSAGE -> {
                transaction.sendResponse(messages.createResponse(200, request));
                GbXmlCodec.Message xml = GbXmlCodec.parse(request.getRawContent(), config.getMaxXmlBytes());
                VideoPlatformEvent.Type type =
                        "Control".equals(xml.root())
                                ? VideoPlatformEvent.Type.CONTROL
                                : VideoPlatformEvent.Type.QUERY;
                VideoPlatformEvent value = event(session, type);
                value.setCmdType(xml.cmdType());
                value.setSn(xml.sn());
                value.setTargetGbId(xml.deviceId());
                value.setPayload(xml.fields());
                backend.platformEvent(value);
            }
            default -> transaction.sendResponse(messages.createResponse(405, request));
        }
    }

    /** 处理上级平台对本平台请求的响应；返回是否由级联链路处理。 */
    boolean handleResponse(ResponseEvent event) throws Exception {
        Response response = event.getResponse();
        ClientTransaction transaction = event.getClientTransaction();
        Outgoing pending =
                transaction != null && transaction.getApplicationData() instanceof Outgoing value
                        ? value
                        : outgoing.get(callId(response));
        if (pending == null) return false;
        int status = response.getStatusCode();
        if (status < 200) return true;
        String method = ((CSeqHeader) response.getHeader(CSeqHeader.NAME)).getMethod();
        if (status == 401 && Request.REGISTER.equals(method) && !pending.retried()) {
            WWWAuthenticateHeader challenge =
                    (WWWAuthenticateHeader) response.getHeader(WWWAuthenticateHeader.NAME);
            if (challenge != null) {
                outgoing.remove(callId(response), pending);
                register(pending.session(), pending.command(), challenge);
                return true;
            }
        }
        outgoing.remove(callId(response), pending);
        VideoPlatformEvent.Type type =
                switch (pending.command().getType()) {
                    case REGISTER, UNREGISTER -> VideoPlatformEvent.Type.REGISTER_RESULT;
                    case KEEPALIVE -> VideoPlatformEvent.Type.KEEPALIVE_RESULT;
                    default -> VideoPlatformEvent.Type.KEEPALIVE_RESULT;
                };
        boolean success = status < 300;
        ExpiresHeader expires = (ExpiresHeader) response.getHeader(ExpiresHeader.NAME);
        backend.platformEvent(
                event(pending.session(), type)
                        .setRequestId(pending.command().getRequestId())
                        .setStatusCode(status)
                        .setExpires(expires == null ? pending.command().getExpires() : expires.getExpires()));
        return true;
    }

    /**
     * 清理过期的待应答请求，避免服务端不应答时堆积。
     *
     * <p>上级的点播事务过期时回 408，不让上级一直等一个不会到来的应答。
     */
    void expire() {
        long now = System.currentTimeMillis();
        outgoing.entrySet().removeIf(entry -> entry.getValue().deadline() < now);
        for (Map.Entry<String, Incoming> entry : new ArrayList<>(incoming.entrySet())) {
            Incoming pending = entry.getValue();
            if (pending.deadline() >= now) continue;
            incoming.remove(entry.getKey(), pending);
            pending.session().callInvites.remove(pending.callId());
            try {
                pending.transaction()
                        .sendResponse(messages.createResponse(408, pending.transaction().getRequest()));
            } catch (Exception ex) {
                log.warn("[expire][上级请求{}超时应答失败]", entry.getKey());
            }
        }
    }

    /** 停机时清空级联状态，不再接受上级请求。 */
    void close() {
        sessions.clear();
        outgoing.clear();
        incoming.clear();
    }

    /** 解析上级点播请求的目标通道与媒体参数。 */
    private void readInviteTarget(Request request, VideoPlatformEvent value) {
        ToHeader to = (ToHeader) request.getHeader(ToHeader.NAME);
        if (to != null && to.getAddress().getURI() instanceof SipURI uri) value.setTargetGbId(uri.getUser());
        byte[] raw = request.getRawContent();
        if (raw == null || raw.length > 16384) return;
        String sdp = new String(raw, StandardCharsets.UTF_8);
        String host = null;
        Integer port = null;
        String ssrc = null;
        String sessionType = null;
        String start = null;
        String end = null;
        boolean tcp = false;
        String setup = null;
        for (String line : sdp.split("\r?\n")) {
            if (line.startsWith("c=IN IP4 ")) host = line.substring(9).trim();
            if (line.startsWith("m=video ")) {
                String[] parts = line.split(" +");
                port = Integer.valueOf(parts[1]);
                tcp = line.contains("TCP/RTP/AVP");
            }
            if (line.startsWith("y=")) ssrc = line.substring(2).trim();
            if (line.startsWith("s=")) sessionType = line.substring(2).trim();
            if (line.startsWith("a=setup:")) setup = line.substring(8).trim();
            if (line.startsWith("t=")) {
                String[] parts = line.substring(2).trim().split(" +");
                if (parts.length == 2 && !"0".equals(parts[0])) {
                    start = parts[0];
                    end = parts[1];
                }
            }
        }
        value.setRtpHost(host);
        value.setRtpPort(port);
        value.setSsrc(ssrc);
        value.setSessionType(sessionType);
        value.setStartTime(start);
        value.setEndTime(end);
        value.setStreamMode(
                !tcp ? "UDP" : "active".equalsIgnoreCase(setup) ? "TCP-ACTIVE" : "TCP-PASSIVE");
    }

    private void fillXml(Request request, VideoPlatformEvent value) {
        try {
            GbXmlCodec.Message xml = GbXmlCodec.parse(request.getRawContent(), config.getMaxXmlBytes());
            value.setSn(xml.sn());
            value.setTargetGbId(xml.deviceId());
            value.setPayload(xml.fields());
        } catch (Exception ex) {
            log.debug("[fillXml][上级报文无可解析的国标内容]");
        }
    }

    private String keepaliveBody(Session session) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Notify><CmdType>Keepalive</CmdType><SN>"
                + (sequence.incrementAndGet() % 1000000000L)
                + "</SN><DeviceID>"
                + session.localGbId
                + "</DeviceID><Status>OK</Status></Notify>";
    }

    private VideoPlatformEvent event(Session session, VideoPlatformEvent.Type type) {
        return new VideoPlatformEvent()
                .setGatewayId(config.getGatewayId())
                .setPlatformId(session.platformId)
                .setTenantId(session.tenantId)
                .setType(type)
                .setTimestamp(System.currentTimeMillis());
    }

    private static String callId(javax.sip.message.Message message) {
        return ((CallIdHeader) message.getHeader(CallIdHeader.NAME)).getCallId();
    }
}
