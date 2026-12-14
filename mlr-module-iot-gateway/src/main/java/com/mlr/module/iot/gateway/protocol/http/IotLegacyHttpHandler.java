package com.mlr.module.iot.gateway.protocol.http;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.IotDeviceGetReqDTO;
import com.mlr.module.iot.core.biz.dto.IotDeviceRespDTO;
import com.mlr.module.iot.core.enums.IotDeviceMessageMethodEnum;
import com.mlr.module.iot.core.enums.IotProtocolTypeEnum;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.core.topic.event.IotDeviceEventPostReqDTO;
import com.mlr.module.iot.core.topic.property.IotDevicePropertyPostReqDTO;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import lombok.extern.slf4j.Slf4j;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
/** 仅兼容登记设备的旧 JetLinks 上行，不支持动态注册。 */
@Slf4j
public final class IotLegacyHttpHandler {
    private final IotHttpConfig.LegacyHttpConfig config;
    private final IotDeviceCommonApi devices;
    private final IotDeviceMessageProducer producer;
    private final String serverId;
    public IotLegacyHttpHandler(IotHttpConfig.LegacyHttpConfig config, IotDeviceCommonApi devices,
                                IotDeviceMessageProducer producer, String serverId) {
        this.config = config;
        this.devices = devices;
        this.producer = producer;
        this.serverId = serverId;
    }
    public void register(Router router) {
        if (!config.isEnabled()) return;
        validateConfiguration();
        for (String suffix : new String[]{"online", "offline", "properties/report", "event/:eventId"}) {
            router.post("/:legacyProductKey/:legacyDeviceName/" + suffix)
                    .handler(BodyHandler.create().setHandleFileUploads(false)).blockingHandler(this::handle);
        }
    }
    private void validateConfiguration() {
        Set<String> paths = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        if (config.getBindings() == null || config.getBindings().isEmpty())
            throw new IllegalArgumentException(ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_VALIDATE_CONFIGURATION_MESSAGE);
        for (IotHttpConfig.Binding binding : config.getBindings()) {
            if (binding == null || !segment(binding.getProductKey()) || !segment(binding.getDeviceName())
                    || binding.getDeviceId() == null || binding.getTenantId() == null
                    || binding.getDeviceId() <= 0 || binding.getTenantId() <= 0
                    || blank(binding.getPeerHost()) || blank(binding.getExpectedToken())
                    || !paths.add(binding.getProductKey() + "/" + binding.getDeviceName())
                    || !ids.add(binding.getDeviceId()))
                throw new IllegalArgumentException(ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_VALIDATE_CONFIGURATION_MESSAGE_2);
        }
    }
    private void handle(RoutingContext context) {
        IotHttpConfig.Binding binding = config.getBindings().stream().filter(item ->
                Objects.equals(item.getProductKey(), context.pathParam("legacyProductKey"))
                && Objects.equals(item.getDeviceName(), context.pathParam("legacyDeviceName")))
                .findFirst().orElse(null);
        if (binding == null) { reply(context, 404, com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_HANDLE_MESSAGE); return; }
        String token = context.request().getParam("token");
        if (token == null) token = binding.getMissingTokenValue();
        if (!Objects.equals(binding.getPeerHost(), context.request().remoteAddress().host())
                || blank(token) || !MessageDigest.isEqual(binding.getExpectedToken().getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8))) {
            reply(context, 401, com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_HANDLE_MESSAGE_2); return;
        }
        IotDeviceRespDTO device;
        try {
            device = devices.getDevice(new IotDeviceGetReqDTO().setId(binding.getDeviceId())
                    .setTenantId(binding.getTenantId()).setFresh(true)).getCheckedData();
        } catch (RuntimeException failure) { reply(context, 401, com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_HANDLE_MESSAGE_3); return; }
        if (device == null || !Boolean.TRUE.equals(device.getAuthoritative())
                || !Objects.equals(binding.getDeviceId(), device.getId())
                || !Objects.equals(binding.getTenantId(), device.getTenantId())
                || !Objects.equals(binding.getProductKey(), device.getProductKey())
                || !Objects.equals(binding.getDeviceName(), device.getDeviceName())
                || !IotProtocolTypeEnum.HTTP.getType().equals(device.getProtocolType())) {
            reply(context, 401, com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_HANDLE_MESSAGE_4); return;
        }
        IotDeviceMessage message;
        try { message = decode(context); }
        catch (RuntimeException failure) { reply(context, 400, com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_HANDLE_MESSAGE_5); return; }
        try {
            producer.sendDeviceMessage(message.setDeviceId(device.getId()).setTenantId(device.getTenantId())
                    .setServerId(serverId));
            log.info("[旧 HTTP 上行成功][设备={} 方法={}]", device.getId(), message.getMethod());
            context.response().putHeader("Content-Type", "application/json").end("{\"success\":true,\"code\":0}");
        } catch (RuntimeException failure) { reply(context, 503, com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_7); }
    }
    private IotDeviceMessage decode(RoutingContext context) {
        String path = context.normalizedPath();
        String type = context.request().getHeader("Content-Type");
        boolean state = context.pathParam("eventId") == null
                && (path.endsWith("/online") || path.endsWith("/offline"));
        if (state && type != null && type.toLowerCase(java.util.Locale.ROOT).startsWith("multipart/form-data"))
            return path.endsWith("/online") ? IotDeviceMessage.buildStateUpdateOnline() : IotDeviceMessage.buildStateOffline();
        if (type == null || !type.toLowerCase(java.util.Locale.ROOT).startsWith("application/json"))
            throw new IllegalArgumentException(ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_DECODE_MESSAGE);
        JsonObject body = context.body().asJsonObject();
        if (body == null) throw new IllegalArgumentException(ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_DECODE_MESSAGE_2);
        if (state) return path.endsWith("/online") ? IotDeviceMessage.buildStateUpdateOnline() : IotDeviceMessage.buildStateOffline();
        if (path.endsWith("/properties/report")) {
            JsonObject properties = body.getJsonObject("properties");
            if (properties == null) throw new IllegalArgumentException(ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_DECODE_MESSAGE_3);
            return IotDeviceMessage.requestOf(body.getString("messageId"), IotDeviceMessageMethodEnum.PROPERTY_POST.getMethod(),
                    IotDevicePropertyPostReqDTO.of(properties.getMap()));
        }
        if (!body.containsKey("data")) throw new IllegalArgumentException(ErrorCodeConstants.IOT_LEGACY_HTTP_HANDLER_DECODE_MESSAGE_4);
        return IotDeviceMessage.requestOf(body.getString("messageId"), IotDeviceMessageMethodEnum.EVENT_POST.getMethod(),
                IotDeviceEventPostReqDTO.of(context.pathParam("eventId"), body.getMap().get("data")));
    }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static boolean segment(String value) { return value != null && value.matches("[A-Za-z0-9_-]+"); }
    private static void reply(RoutingContext context, int status, String message) {
        context.response().setStatusCode(status).putHeader("Content-Type", "application/json")
                .end(new JsonObject().put("success", false).put("code", status).put("message", message).encode());
    }
}
