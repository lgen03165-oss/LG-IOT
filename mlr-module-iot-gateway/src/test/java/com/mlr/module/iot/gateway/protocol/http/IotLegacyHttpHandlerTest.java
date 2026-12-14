package com.mlr.module.iot.gateway.protocol.http;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.IotDeviceGetReqDTO;
import com.mlr.module.iot.core.biz.dto.IotDeviceRespDTO;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.core.topic.event.IotDeviceEventPostReqDTO;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
/** 使用真实 HTTP 连接验证兼容边界；远端权威设备查询与消息总线使用隔离替身。 */
class IotLegacyHttpHandlerTest {
    private Vertx vertx;
    private HttpServer server;
    private IotHttpConfig.Binding binding;
    private IotDeviceRespDTO device;
    private IotDeviceCommonApi devices;
    private final List<IotDeviceMessage> messages = new ArrayList<>();
    @BeforeEach
    void 启动隔离服务器() throws Exception {
        binding = new IotHttpConfig.Binding().setProductKey("JRCPSB00B").setDeviceName("JRCPSB00B002")
                .setDeviceId(13L).setTenantId(1L).setPeerHost("127.0.0.1")
                .setExpectedToken("迁移测试凭据").setMissingTokenValue("迁移测试凭据");
        device = new IotDeviceRespDTO().setId(13L).setTenantId(1L).setProductKey("JRCPSB00B")
                .setDeviceName("JRCPSB00B002").setProtocolType("http").setAuthoritative(true);
        devices = mock(IotDeviceCommonApi.class);
        when(devices.getDevice(any())).thenAnswer(invocation -> {
            IotDeviceGetReqDTO request = invocation.getArgument(0);
            assertEquals(13L, request.getId());
            assertEquals(1L, request.getTenantId());
            assertEquals(true, request.getFresh());
            return CommonResult.success(device);
        });
        IotDeviceMessageProducer producer = mock(IotDeviceMessageProducer.class);
        doAnswer(invocation -> { messages.add(invocation.getArgument(0)); return null; })
                .when(producer).sendDeviceMessage(any());
        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        router.post("/topic/sys/:productKey/:deviceName/*").handler(context -> context.response().end("原生路径"));
        new IotLegacyHttpHandler(new IotHttpConfig.LegacyHttpConfig().setEnabled(true).setBindings(List.of(binding)),
                devices, producer, "旧HTTP测试服务").register(router);
        router.route().handler(BodyHandler.create());
        server = vertx.createHttpServer().requestHandler(router).listen(0, "127.0.0.1")
                .toCompletionStage().toCompletableFuture().get();
    }
    @AfterEach
    void 关闭隔离服务器() throws Exception {
        if (server != null) server.close().toCompletionStage().toCompletableFuture().get();
        if (vertx != null) vertx.close().toCompletionStage().toCompletableFuture().get();
    }
    @Test
    void multipart上线返回旧协议成功响应() throws Exception {
        HttpResponse<String> response = post("/JRCPSB00B/JRCPSB00B002/online", "multipart/form-data; boundary=legacy",
                "--legacy\r\nContent-Disposition: form-data; name=\"status\"\r\n\r\nonline\r\n--legacy--\r\n");
        assertEquals(200, response.statusCode());
        assertEquals("{\"success\":true,\"code\":0}", response.body());
        assertEquals(1, messages.size());
        IotDeviceMessage message = messages.get(0);
        assertEquals("thing.state.update", message.getMethod());
        assertEquals(13L, message.getDeviceId());
        assertEquals(1L, message.getTenantId());
        assertEquals("旧HTTP测试服务", message.getServerId());
        assertNotNull(message.getId());
    }
    @Test
    void 凭据不符拒绝且不发消息() throws Exception {
        assertEquals(401, post("/JRCPSB00B/JRCPSB00B002/online?token=wrong", "application/json", "{}").statusCode());
        assertTrue(messages.isEmpty());
        verifyNoInteractions(devices);
    }
    @Test
    void 不信任转发头和不匹配套接字地址() throws Exception {
        binding.setPeerHost("118.74.42.201");
        assertEquals(401, post("/JRCPSB00B/JRCPSB00B002/online", "application/json", "{}").statusCode());
        assertTrue(messages.isEmpty());
    }
    @Test
    void 未登记设备与注册路径返回未找到() throws Exception {
        assertEquals(404, post("/JRCPSB00B/JRCPSB00B003/online", "application/json", "{}").statusCode());
        assertEquals(404, post("/JRCPSB00B/JRCPSB00B002/register", "application/json", "{}").statusCode());
        assertTrue(messages.isEmpty());
    }
    @Test
    void 每次读取权威数据并拒绝租户撤销() throws Exception {
        assertEquals(200, post("/JRCPSB00B/JRCPSB00B002/online", "application/json", "{}").statusCode());
        device.setTenantId(2L);
        assertEquals(401, post("/JRCPSB00B/JRCPSB00B002/online", "application/json", "{}").statusCode());
        assertEquals(1, messages.size());
        verify(devices, times(2)).getDevice(any());
    }
    @Test
    void 旧Hub缺少权威确认必须拒绝() throws Exception {
        device.setAuthoritative(null);
        assertEquals(401, post("/JRCPSB00B/JRCPSB00B002/online", "application/json", "{}").statusCode());
        assertTrue(messages.isEmpty());
    }
    @Test
    void JSON属性与事件转换标准上行() throws Exception {
        assertEquals(200, post("/JRCPSB00B/JRCPSB00B002/properties/report", "application/json",
                "{\"properties\":{\"temperature\":23}}").statusCode());
        assertEquals("thing.property.post", messages.get(0).getMethod());
        assertEquals(Map.of("temperature", 23), messages.get(0).getParams());
        assertEquals(200, post("/JRCPSB00B/JRCPSB00B002/event/alarm", "application/json",
                "{\"data\":{\"level\":2}}").statusCode());
        assertEquals("thing.event.post", messages.get(1).getMethod());
        IotDeviceEventPostReqDTO event = (IotDeviceEventPostReqDTO) messages.get(1).getParams();
        assertEquals("alarm", event.getIdentifier());
        assertEquals(Map.of("level", 2), event.getValue());
    }
    @Test
    void multipart事件与畸形JSON不得假成功() throws Exception {
        assertEquals(400, post("/JRCPSB00B/JRCPSB00B002/event/alarm", "multipart/form-data; boundary=legacy", "--legacy--\r\n").statusCode());
        assertEquals(400, post("/JRCPSB00B/JRCPSB00B002/properties/report", "application/json", "{").statusCode());
        assertEquals(400, post("/JRCPSB00B/JRCPSB00B002/online", "application/json", "{").statusCode());
        assertTrue(messages.isEmpty());
    }
    @Test
    void 原生上行路径不被旧兼容路由拦截() throws Exception {
        HttpResponse<String> response = post("/topic/sys/P/D/thing/property/post", "application/json", "{}");
        assertEquals(200, response.statusCode());
        assertEquals("原生路径", response.body());
        assertTrue(messages.isEmpty());
    }
    @Test
    void 未配置缺省凭据不得隐式使用期望凭据() throws Exception {
        binding.setMissingTokenValue(null);
        assertEquals(401, post("/JRCPSB00B/JRCPSB00B002/online", "application/json", "{}").statusCode());
        assertTrue(messages.isEmpty());
    }
    @Test
    void 上下线同名事件仍按事件上报() throws Exception {
        assertEquals(200, post("/JRCPSB00B/JRCPSB00B002/event/online", "application/json", "{\"data\":{}}").statusCode());
        assertEquals("thing.event.post", messages.get(0).getMethod());
        assertEquals(200, post("/JRCPSB00B/JRCPSB00B002/offline", "multipart/form-data; boundary=legacy", "--legacy--\r\n").statusCode());
        assertEquals("thing.state.update", messages.get(1).getMethod());
    }
    @Test
    void 默认关闭不注册兼容入口() throws Exception {
        Router disabledRouter = Router.router(vertx);
        new IotLegacyHttpHandler(new IotHttpConfig().getLegacy(), devices,
                mock(IotDeviceMessageProducer.class), "关闭测试").register(disabledRouter);
        HttpServer disabled = vertx.createHttpServer().requestHandler(disabledRouter).listen(0, "127.0.0.1")
                .toCompletionStage().toCompletableFuture().get();
        try {
            HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                    URI.create("http://127.0.0.1:" + disabled.actualPort() + "/JRCPSB00B/JRCPSB00B002/online"))
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(404, response.statusCode());
        } finally { disabled.close().toCompletionStage().toCompletableFuture().get(); }
    }
    private HttpResponse<String> post(String path, String contentType, String body) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.actualPort() + path))
                .header("Content-Type", contentType).header("X-Forwarded-For", "118.74.42.201")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
}
