package com.mlr.module.iot.api.device;

import com.mlr.module.iot.core.biz.dto.IotDeviceGetReqDTO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.dataobject.product.IotProductDO;
import com.mlr.module.iot.service.device.IotDeviceService;
import com.mlr.module.iot.service.product.IotProductService;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IotDeviceFreshQueryTest {
    @Test
    void freshQueryUsesTenantScopedDatabaseReadsAndRestoresContext() {
        IotDeviceService devices = mock(IotDeviceService.class);
        IotProductService products = mock(IotProductService.class);
        IoTDeviceApiImpl api = api(devices, products);
        IotDeviceDO device = new IotDeviceDO().setId(71L).setProductId(9L).setDeviceName("测试设备").setConfig("{\"httpCamera\":{\"token\":\"internal-secret\"}}");
        device.setTenantId(27L);
        IotProductDO product = new IotProductDO().setId(9L).setProtocolType("tcp").setSerializeType("binary");
        product.setTenantId(27L);
        when(devices.getDevice(71L)).thenAnswer(invocation -> {
            assertEquals(27L, TenantContextHolder.getTenantId());
            assertFalse(TenantContextHolder.isIgnore());
            return device;
        });
        when(products.getProduct(9L)).thenReturn(product);
        TenantContextHolder.setTenantId(88L);
        try {
            var result = api.getDevice(new IotDeviceGetReqDTO().setId(71L).setFresh(true).setTenantId(27L)).getCheckedData();
            assertEquals(27L, result.getTenantId());
            assertEquals("tcp", result.getProtocolType());
            assertTrue(result.getAuthoritative());
            assertFalse(result.getConfig().contains("internal-secret"));
            assertEquals(88L, TenantContextHolder.getTenantId());
            verify(devices, never()).getDeviceFromCache(anyLong());
            verify(products, never()).getProductFromCache(anyLong());
            doReturn(null).when(devices).getDevice(71L);
            assertNull(api.getDevice(new IotDeviceGetReqDTO().setId(71L).setFresh(true).setTenantId(27L)).getCheckedData());
        } finally { TenantContextHolder.clear(); }
    }

    @Test
    void missingTenantAndForeignTenantCannotResolveBinding() {
        IotDeviceService devices = mock(IotDeviceService.class);
        IotProductService products = mock(IotProductService.class);
        IoTDeviceApiImpl api = api(devices, products);
        assertThrows(IllegalArgumentException.class, () -> api.getDevice(new IotDeviceGetReqDTO().setId(71L).setFresh(true)));
        verifyNoInteractions(devices, products);
        IotDeviceDO foreign = new IotDeviceDO().setId(71L);
        foreign.setTenantId(28L);
        when(devices.getDevice(71L)).thenReturn(foreign);
        assertNull(api.getDevice(new IotDeviceGetReqDTO().setId(71L).setFresh(true).setTenantId(27L)).getCheckedData());
        verifyNoInteractions(products);
    }

    @Test
    void cameraLookupRejectsUnknownDuplicateAndForeignTenant() throws Exception {
        IotDeviceService devices = mock(IotDeviceService.class);
        IotProductService products = mock(IotProductService.class);
        IoTDeviceApiImpl api = api(devices, products);
        org.springframework.mock.web.MockHttpServletRequest request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setAttribute(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_VERIFIED_ATTRIBUTE, true);
        request.addHeader(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_ID_HEADER, "iot-gateway");
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(new org.springframework.web.context.request.ServletRequestAttributes(request));
        var req = new com.mlr.module.iot.core.biz.dto.IotCameraDeviceGetReqDTO().setTenantId(27L).setExternalId("camera-1");
        IotDeviceDO camera = new IotDeviceDO().setId(71L).setProductId(9L).setConfig("{\"httpCamera\":{\"adapter\":\"ipnc-v1\",\"enabled\":true,\"externalId\":\"camera-1\"}}");
        camera.setTenantId(27L);
        IotProductDO product = new IotProductDO().setId(9L).setProtocolType("http"); product.setTenantId(27L);
        when(devices.getDeviceListByCondition(null, null)).thenReturn(java.util.List.of(camera));
        when(products.getProduct(9L)).thenReturn(product);
        try {
            var result = api.getCameraDevice(req).getCheckedData();
            assertEquals(71L, result.getId()); assertTrue(result.getAuthoritative());
            assertNotNull(result.getConfig());
            when(products.getProduct(9L)).thenReturn(null);
            assertEquals(org.springframework.http.HttpStatus.UNAUTHORIZED, assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> api.getCameraDevice(req)).getStatusCode());
            product.setProtocolType("mqtt"); when(products.getProduct(9L)).thenReturn(product);
            assertEquals(org.springframework.http.HttpStatus.UNAUTHORIZED, assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> api.getCameraDevice(req)).getStatusCode());
            product.setProtocolType("http");
            product.setTenantId(28L);
            assertEquals(org.springframework.http.HttpStatus.UNAUTHORIZED, assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> api.getCameraDevice(req)).getStatusCode());
            product.setTenantId(27L);
            String validConfig=camera.getConfig();
            camera.setConfig(validConfig.replace("\"enabled\":true", "\"enabled\":false"));
            assertEquals(org.springframework.http.HttpStatus.UNAUTHORIZED, assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> api.getCameraDevice(req)).getStatusCode());
            camera.setConfig(validConfig.replace("ipnc-v1", "invalid-adapter"));
            assertEquals(org.springframework.http.HttpStatus.UNAUTHORIZED, assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> api.getCameraDevice(req)).getStatusCode());
            camera.setConfig(validConfig);
            camera.setDeviceName("camera-1").setConfig("{\"httpCamera\":\"损坏配置\"}");
            org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(api).build()
                    .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/rpc-api/iot/device/camera-get")
                            .requestAttr(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_VERIFIED_ATTRIBUTE, true)
                            .header(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_ID_HEADER, "iot-gateway")
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content("{\"tenantId\":27,\"externalId\":\"camera-1\"}"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
            camera.setConfig("{}");
            assertNull(api.getCameraDevice(req).getCheckedData());
            camera.setDeviceName("unrelated").setConfig("{\"httpCamera\":\"损坏配置\"}");
            assertNull(api.getCameraDevice(req).getCheckedData());
            camera.setConfig(validConfig);
            when(devices.getDeviceListByCondition(null, null)).thenReturn(java.util.List.of(camera, camera));
            assertEquals(org.springframework.http.HttpStatus.UNAUTHORIZED, assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> api.getCameraDevice(req)).getStatusCode());
            org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(api).build()
                    .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/rpc-api/iot/device/camera-get")
                            .requestAttr(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_VERIFIED_ATTRIBUTE, true)
                            .header(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_ID_HEADER, "iot-gateway")
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content("{\"tenantId\":27,\"externalId\":\"camera-1\"}"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value(401));
            when(devices.getDeviceListByCondition(null, null)).thenReturn(java.util.List.of());
            assertNull(api.getCameraDevice(req).getCheckedData());
            camera.setTenantId(28L);
            when(devices.getDeviceListByCondition(null, null)).thenReturn(java.util.List.of(camera));
            assertNull(api.getCameraDevice(req).getCheckedData());
        } finally { TenantContextHolder.clear(); org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes(); }
    }

    @Test
    void unsignedAndWrongServiceCannotReadCameraOrWriteImage() {
        IotDeviceService devices = mock(IotDeviceService.class);
        IotProductService products = mock(IotProductService.class);
        IoTDeviceApiImpl api = api(devices, products);
        org.springframework.mock.web.MockHttpServletRequest request = new org.springframework.mock.web.MockHttpServletRequest();
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(new org.springframework.web.context.request.ServletRequestAttributes(request));
        try {
            assertEquals(org.springframework.http.HttpStatus.UNAUTHORIZED, assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> api.getCameraDevice(new com.mlr.module.iot.core.biz.dto.IotCameraDeviceGetReqDTO())).getStatusCode());
            assertEquals(org.springframework.http.HttpStatus.UNAUTHORIZED, assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> api.uploadCameraImages(new com.mlr.module.iot.core.biz.dto.IotCameraImageUploadReqDTO())).getStatusCode());
            request.setAttribute(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_VERIFIED_ATTRIBUTE, true);
            request.addHeader(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_ID_HEADER, "other-service");
            assertEquals(org.springframework.http.HttpStatus.FORBIDDEN, assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> api.getCameraDevice(new com.mlr.module.iot.core.biz.dto.IotCameraDeviceGetReqDTO())).getStatusCode());
            verifyNoInteractions(devices, products);
        } finally { org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes(); }
    }

    @Test
    void cameraRpcWireRejectsUnsignedRequestWithRealHttpStatus() throws Exception {
        IotDeviceService devices = mock(IotDeviceService.class);
        IotProductService products = mock(IotProductService.class);
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(api(devices, products)).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/rpc-api/iot/device/camera-get")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"tenantId\":1,\"externalId\":\"camera-1\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/rpc-api/iot/device/camera-images")
                .requestAttr(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_VERIFIED_ATTRIBUTE, true)
                .header(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_ID_HEADER, "other-service")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"tenantId\":1,\"deviceId\":71}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        verifyNoInteractions(devices, products);
    }

    @Test
    void cameraRpcFilterChainRequiresSignatureEvenInLogOnlyMode() throws Exception {
        IotDeviceService devices = mock(IotDeviceService.class);
        IotProductService products = mock(IotProductService.class);
        var imageService = mock(com.mlr.module.iot.service.device.IotCameraImageService.class);
        IoTDeviceApiImpl api = api(devices, products);
        ReflectionTestUtils.setField(api, "cameraImageService", imageService);
        String secret = "dummy-camera-rpc-signature-test-key-32bytes";
        var properties = new com.mlr.module.iot.core.security.IotSecurityProperties();
        properties.getInternalAuth().setMode(com.mlr.module.iot.core.security.IotSecurityProperties.InternalAuthMode.LOG_ONLY);
        properties.getInternalAuth().setSecret(secret);
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(api)
                .addFilters(new com.mlr.module.iot.core.security.RpcServiceAuthenticationFilter(properties)).build();
        for (String path : java.util.List.of("/rpc-api/iot/device/camera-get", "/rpc-api/iot/device/camera-images")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"tenantId\":1,\"externalId\":\"camera-1\"}"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
            mvc.perform(signedCameraRequest(path, "wrong-key", "iot-gateway"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
            mvc.perform(signedCameraRequest(path, secret, "other-service"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        }
        verifyNoInteractions(devices, products, imageService);
        when(devices.getDeviceListByCondition(null, null)).thenReturn(java.util.List.of());
        mvc.perform(signedCameraRequest("/rpc-api/iot/device/camera-get", secret, "iot-gateway"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        verify(devices).getDeviceListByCondition(null, null);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder signedCameraRequest(String path, String secret, String service) {
        long timestamp = System.currentTimeMillis();
        String payload = com.mlr.module.iot.core.security.InternalHeaderSigner.rpcPayload(service, "POST", path);
        String signature = com.mlr.module.iot.core.security.InternalHeaderSigner.sign(com.mlr.module.iot.core.security.InternalHeaderSigner.RPC_SERVICE, payload, timestamp, secret.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .header(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_ID_HEADER, service)
                .header(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_TIMESTAMP_HEADER, timestamp)
                .header(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_SIGNATURE_HEADER, signature)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"tenantId\":1,\"externalId\":\"camera-1\"}");
    }

    private IoTDeviceApiImpl api(IotDeviceService devices, IotProductService products) {
        IoTDeviceApiImpl api = new IoTDeviceApiImpl();
        ReflectionTestUtils.setField(api, "deviceService", devices);
        ReflectionTestUtils.setField(api, "productService", products);
        return api;
    }

    @Test
    void relayLookupRequiresUniqueTenantDeviceAndMatchingProduct() {
        IotDeviceService devices = mock(IotDeviceService.class);
        IotProductService products = mock(IotProductService.class);
        IoTDeviceApiImpl api = api(devices, products);
        String name = "000000000000001";
        var request = new IotDeviceGetReqDTO().setTenantId(27L).setFresh(true).setProductKey("relay");
        assertThrows(IllegalArgumentException.class, () -> api.getDevice(request));
        request.setDeviceName(name);
        var device = new IotDeviceDO().setId(71L).setProductId(9L).setProductKey("relay")
                .setDeviceName(name).setConfig("{}");
        device.setTenantId(27L);
        var product = new IotProductDO().setId(9L).setProductKey("relay").setProtocolType("mqtt");
        product.setTenantId(27L);
        var names = java.util.List.of(name);
        when(devices.getDeviceListByProductKeyAndNames("relay", names)).thenAnswer(call -> {
            assertEquals(27L, TenantContextHolder.getTenantId());
            assertFalse(TenantContextHolder.isIgnore());
            return java.util.List.of(device);
        });
        when(products.getProduct(9L)).thenReturn(product);
        var result = api.getDevice(request).getCheckedData();
        assertTrue(result.getAuthoritative());
        assertEquals("mqtt", result.getProtocolType());
        assertEquals(71L, result.getId());
        assertNull(result.getConfig());
        verify(devices, never()).getDeviceFromCache(anyString(), anyString());
        product.setProductKey("other");
        assertNull(api.getDevice(request).getCheckedData());
        product.setProductKey("relay");
        device.setTenantId(28L);
        assertNull(api.getDevice(request).getCheckedData());
        device.setTenantId(27L);
        doReturn(java.util.List.of(device, device)).when(devices).getDeviceListByProductKeyAndNames("relay", names);
        assertNull(api.getDevice(request).getCheckedData());
    }
}
