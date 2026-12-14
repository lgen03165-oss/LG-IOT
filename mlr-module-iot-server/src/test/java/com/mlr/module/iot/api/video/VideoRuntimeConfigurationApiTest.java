package com.mlr.module.iot.api.video;

import com.mlr.module.iot.core.security.InternalHeaderConstants;
import com.mlr.module.iot.core.security.InternalHeaderSigner;
import com.mlr.module.iot.core.security.IotSecurityProperties;
import com.mlr.module.iot.core.security.RpcServiceAuthenticationFilter;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.nio.charset.StandardCharsets;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 运行绑定开关只读回查的真实签名过滤链验证。 */
class VideoRuntimeConfigurationApiTest {
    private static final String PATH = "/rpc-api/iot/video/runtime-configuration";
    private static final String SECRET = "dummy-runtime-configuration-secret-1234567890";
    @Test void onlySignedGatewayReadsBoundSwitchesEvenWhenFilterIsLogOnly() throws Exception {
        var video = new VideoRuntimeProperties();
        video.setEnabled(true); video.setRecordTasksEnabled(false); video.setRecordPlanEnabled(true);
        video.setGatewaySecret("禁止返回的凭据"); video.setHookSecret("禁止返回的回调凭据");
        var controller = new VideoRuntimeConfigurationApi(video);
        var security = new IotSecurityProperties();
        security.getInternalAuth().setMode(IotSecurityProperties.InternalAuthMode.LOG_ONLY);
        security.getInternalAuth().setSecret(SECRET);
        var mvc = MockMvcBuilders.standaloneSetup(controller).addFilters(new RpcServiceAuthenticationFilter(security)).build();
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(signed("dummy-wrong-key", "iot-gateway")).andExpect(status().isUnauthorized());
        mvc.perform(signed(SECRET, "other-service")).andExpect(status().isForbidden());
        mvc.perform(signed(SECRET, "iot-gateway")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.recordTasksEnabled").value(false))
                .andExpect(jsonPath("$.data.recordPlanEnabled").value(true))
                .andExpect(jsonPath("$.data.gatewaySecret").doesNotExist())
                .andExpect(jsonPath("$.data.hookSecret").doesNotExist());
        video.setEnabled(false); video.setRecordTasksEnabled(true); video.setRecordPlanEnabled(false);
        mvc.perform(signed(SECRET, "iot-gateway")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.recordTasksEnabled").value(true))
                .andExpect(jsonPath("$.data.recordPlanEnabled").value(false));
    }
    private MockHttpServletRequestBuilder signed(String key, String service) {
        long timestamp = System.currentTimeMillis();
        String signature = InternalHeaderSigner.sign(InternalHeaderSigner.RPC_SERVICE,
                InternalHeaderSigner.rpcPayload(service, "GET", PATH), timestamp, key.getBytes(StandardCharsets.UTF_8));
        return get(PATH).header(InternalHeaderConstants.RPC_SERVICE_ID_HEADER, service)
                .header(InternalHeaderConstants.RPC_SERVICE_TIMESTAMP_HEADER, timestamp)
                .header(InternalHeaderConstants.RPC_SERVICE_SIGNATURE_HEADER, signature);
    }
}
