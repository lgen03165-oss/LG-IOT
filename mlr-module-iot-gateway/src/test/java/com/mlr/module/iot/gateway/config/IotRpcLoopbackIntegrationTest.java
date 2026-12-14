package com.mlr.module.iot.gateway.config;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.security.InternalHeaderConstants;
import com.mlr.module.iot.core.security.InternalHeaderSigner;
import com.mlr.module.iot.core.security.IotSecurityProperties;
import com.mlr.module.iot.core.security.RpcServiceAuthenticationFilter;
import com.mlr.module.iot.core.biz.dto.IotDeviceAuthReqDTO;
import com.mlr.module.iot.gateway.service.device.remote.IotDeviceApiImpl;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Real loopback HTTP from the gateway's RestTemplate into the Hub's RPC authentication filter. */
class IotRpcLoopbackIntegrationTest {

    private static final String SECRET = "fake-internal-header-secret-for-tests-only-32";
    private static final String OTHER_SECRET = "fake-other-internal-header-secret-for-tests-only-32";
    private static final String SERVICE = "iot-gateway";
    private static final String PATH = "/rpc-api/iot/device/auth";

    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<HttpHeaders> lastHeaders = new AtomicReference<>();
    private final AtomicInteger lastStatus = new AtomicInteger();
    private RpcServiceAuthenticationFilter filter;

    @BeforeEach
    void startLoopback() throws IOException {
        IotSecurityProperties properties = new IotSecurityProperties();
        properties.getInternalAuth().setMode(IotSecurityProperties.InternalAuthMode.ENFORCE);
        properties.getInternalAuth().setSecret(SECRET);
        filter = new RpcServiceAuthenticationFilter(properties);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopLoopback() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void gatewayDeviceRestTemplateSignaturePassesHubEnforce() {
        CommonResult<Boolean> result = gateway(SECRET).authDevice(new IotDeviceAuthReqDTO());
        assertEquals(Boolean.TRUE, result.getData());
        assertEquals(SERVICE, lastHeaders.get().getFirst(InternalHeaderConstants.RPC_SERVICE_ID_HEADER));
    }

    @Test
    void unsignedAndWrongSecretRequestsAreRejected() {
        assertEquals(401, send("POST", PATH, new HttpHeaders()));
        CommonResult<Boolean> result = gateway(OTHER_SECRET).authDevice(new IotDeviceAuthReqDTO());
        assertNotEquals(0, result.getCode());
        assertEquals(401, lastStatus.get());
    }

    @Test
    void capturedSignatureCannotBeReusedForAnotherPathOrMethod() {
        assertEquals(Boolean.TRUE, gateway(SECRET).authDevice(new IotDeviceAuthReqDTO()).getData());
        HttpHeaders signed = signatureHeaders(lastHeaders.get());
        assertEquals(401, send("POST", "/rpc-api/iot/device/register", signed));
        assertEquals(401, send("GET", PATH, signed));
    }

    @Test
    void validButExpiredSignatureIsRejected() {
        long timestamp = System.currentTimeMillis() - 300_001L;
        HttpHeaders headers = signedHeaders(timestamp);
        assertEquals(401, send("POST", PATH, headers));
    }

    @Test
    void sameSignatureCanBeReplayedWithinWindowUnderCurrentProtocol() {
        assertEquals(Boolean.TRUE, gateway(SECRET).authDevice(new IotDeviceAuthReqDTO()).getData());
        HttpHeaders signed = signatureHeaders(lastHeaders.get());
        assertEquals(200, send("POST", PATH, signed));
        assertEquals(200, send("POST", PATH, signed));
    }

    private IotDeviceApiImpl gateway(String secret) {
        IotRpcInternalAuthProperties auth = new IotRpcInternalAuthProperties();
        auth.setSecret(secret);
        IotGatewayProperties.RpcProperties rpc = new IotGatewayProperties.RpcProperties();
        rpc.setUrl(baseUrl);
        rpc.setConnectTimeout(Duration.ofSeconds(2));
        rpc.setReadTimeout(Duration.ofSeconds(2));
        IotGatewayProperties properties = new IotGatewayProperties();
        properties.setRpc(rpc);
        IotDeviceApiImpl gateway = new IotDeviceApiImpl();
        ReflectionTestUtils.setField(gateway, "gatewayProperties", properties);
        ReflectionTestUtils.setField(gateway, "rpcSignatureInterceptor", new IotRpcSignatureInterceptor(auth, SERVICE));
        gateway.init();
        return gateway;
    }

    private HttpHeaders signedHeaders(long timestamp) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(InternalHeaderConstants.RPC_SERVICE_ID_HEADER, SERVICE);
        headers.set(InternalHeaderConstants.RPC_SERVICE_TIMESTAMP_HEADER, Long.toString(timestamp));
        headers.set(InternalHeaderConstants.RPC_SERVICE_SIGNATURE_HEADER,
                InternalHeaderSigner.sign(InternalHeaderSigner.RPC_SERVICE,
                        InternalHeaderSigner.rpcPayload(SERVICE, "POST", PATH), timestamp,
                        SECRET.getBytes(StandardCharsets.UTF_8)));
        return headers;
    }

    private HttpHeaders signatureHeaders(HttpHeaders received) {
        HttpHeaders headers = new HttpHeaders();
        for (String name : new String[]{InternalHeaderConstants.RPC_SERVICE_ID_HEADER,
                InternalHeaderConstants.RPC_SERVICE_TIMESTAMP_HEADER,
                InternalHeaderConstants.RPC_SERVICE_SIGNATURE_HEADER}) {
            headers.set(name, received.getFirst(name));
        }
        return headers;
    }

    private int send(String method, String path, HttpHeaders headers) {
        try {
            return new RestTemplate().exchange(baseUrl + path, HttpMethod.valueOf(method),
                    new HttpEntity<>("{}", headers), String.class).getStatusCode().value();
        } catch (HttpStatusCodeException exception) {
            return exception.getStatusCode().value();
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        MockHttpServletRequest request = new MockHttpServletRequest(exchange.getRequestMethod(),
                exchange.getRequestURI().getRawPath());
        HttpHeaders headers = new HttpHeaders();
        exchange.getRequestHeaders().forEach((name, values) -> {
            request.addHeader(name, values.toArray());
            headers.put(name, List.copyOf(values));
        });
        lastHeaders.set(headers);
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        try {
            filter.doFilter(request, response, chain);
            if (chain.getRequest() == null) {
                lastStatus.set(response.getStatus());
                exchange.sendResponseHeaders(response.getStatus(), -1);
            } else {
                lastStatus.set(200);
                byte[] body = "{\"code\":0,\"data\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        } catch (Exception exception) {
            exchange.sendResponseHeaders(500, -1);
        } finally {
            exchange.close();
        }
    }
}
