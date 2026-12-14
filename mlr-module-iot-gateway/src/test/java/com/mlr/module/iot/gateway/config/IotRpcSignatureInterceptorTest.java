package com.mlr.module.iot.gateway.config;

import com.mlr.module.iot.core.security.InternalHeaderConstants;
import com.mlr.module.iot.core.security.InternalHeaderSigner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class IotRpcSignatureInterceptorTest {

    private static final String SECRET = "fake-internal-header-secret-for-tests-only-32";
    private static final String SERVICE = "iot-gateway";

    @Test
    void rpcRequestIsSignedOnCanonicalPathSoServerFilterAccepts() {
        HttpHeaders headers = send(SECRET, "/rpc-api/iot/device/auth?from=probe");

        String ts = headers.getFirst(InternalHeaderConstants.RPC_SERVICE_TIMESTAMP_HEADER);
        String sign = headers.getFirst(InternalHeaderConstants.RPC_SERVICE_SIGNATURE_HEADER);
        assertEquals(SERVICE, headers.getFirst(InternalHeaderConstants.RPC_SERVICE_ID_HEADER));
        assertNotNull(ts);
        // 与 RpcServiceAuthenticationFilter 相同的验签口径：自报服务编号、方法、规范化路径（不含查询串）
        assertTrue(InternalHeaderSigner.verify(InternalHeaderSigner.RPC_SERVICE,
                InternalHeaderSigner.rpcPayload(SERVICE, "POST", "/rpc-api/iot/device/auth"),
                Long.parseLong(ts), sign, SECRET.getBytes(StandardCharsets.UTF_8),
                System.currentTimeMillis(), 300_000L));
        assertFalse(InternalHeaderSigner.verify(InternalHeaderSigner.RPC_SERVICE,
                InternalHeaderSigner.rpcPayload(SERVICE, "POST", "/rpc-api/iot/device/register"),
                Long.parseLong(ts), sign, SECRET.getBytes(StandardCharsets.UTF_8),
                System.currentTimeMillis(), 300_000L), "签名必须绑定具体路径");
    }

    @Test
    void weakOrMissingSecretSendsUnsignedButStillCalls() {
        for (String weak : new String[]{null, "", "short-secret"}) {
            HttpHeaders headers = send(weak, "/rpc-api/iot/video/authenticate");
            assertNull(headers.getFirst(InternalHeaderConstants.RPC_SERVICE_SIGNATURE_HEADER));
            assertNull(headers.getFirst(InternalHeaderConstants.RPC_SERVICE_ID_HEADER));
        }
    }

    @Test
    void nonRpcRequestIsLeftUntouched() {
        HttpHeaders headers = send(SECRET, "/admin-api/iot/device/get");
        assertNull(headers.getFirst(InternalHeaderConstants.RPC_SERVICE_SIGNATURE_HEADER));
    }

    private HttpHeaders send(String secret, String path) {
        IotRpcInternalAuthProperties properties = new IotRpcInternalAuthProperties();
        properties.setSecret(secret);
        RestTemplate restTemplate = new RestTemplateBuilder().rootUri("http://iot.test:48191")
                .requestFactory(SimpleClientHttpRequestFactory.class)
                .additionalInterceptors(new IotRpcSignatureInterceptor(properties, SERVICE)).build();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        AtomicReference<HttpHeaders> captured = new AtomicReference<>();
        server.expect(request -> captured.set(HttpHeaders.readOnlyHttpHeaders(request.getHeaders())))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"code\":0}", MediaType.APPLICATION_JSON));
        restTemplate.postForObject(path, "{}", String.class);
        server.verify();
        return captured.get();
    }

}
