package com.mlr.module.iot.service.video.camera;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.common.util.json.JsonUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties.CameraConnection;
import java.io.StringReader;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

/** 设备常看位置与单次巡视；列表沿设备返回，国标编号受指令单字节范围约束。 */
@Service
@RequiredArgsConstructor
public class VideoCameraControls {
    private final VideoRuntimeProperties properties;
    private final VideoChannelService channels;
    private final VideoCameraClient client;
    @jakarta.annotation.Resource private com.mlr.module.iot.service.video.runtime.VideoRuntimeService runtime;

    public record Preset(int id, String name) {}
    public record Point(int presetId, int speed, int delaySeconds) {}
    public record Limits(int minPoints, int maxPoints, int minSpeed, int maxSpeed, int minDelay, int maxDelay, int maxPreset) {}
    public record State(List<Preset> presets, List<Point> patrol, int patrolId, Limits limits, Map<String, Boolean> features) {}

    public State state(Long channelId) {
        var channel = channels.getChannel(channelId);
        if (!properties.isEnabled() || properties.getDisabledTenants().contains(TenantContextHolder.getRequiredTenantId()))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        if (!properties.getCameraConnections().containsKey(channelId)) {
            if (channel != null && Objects.equals(channel.getTenantId(), TenantContextHolder.getRequiredTenantId())
                    && channel.getDeviceId() != null && "GB28181".equals(channel.getSourceType())
                    && properties.getMobilePtzVerifiedChannels().contains(channelId)) {
                boolean presetsVerified = properties.getMobilePresetVerifiedChannels().contains(channelId);
                // 255为国标指令可传的编号范围，不作为设备容量；未接通的巡视限制仍为0。
                return new State(presetsVerified ? presets(channelId) : List.of(), List.of(), 0,
                        new Limits(0, 0, 0, 0, 0, 0, presetsVerified ? 255 : 0),
                        Map.of("presets", presetsVerified, "patrol", false, "autoFocus", false,
                                "calibration", false, "presetNaming", false));
            }
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        }
        var connection = connection(channelId);
        var presets = presets(channelId);
        Map<?, ?> capability = json(client.request(connection, "GET", path(connection, "OneTimePatrolParam/capabilities?format=json"), null));
        Map<?, ?> list = map(map(capability.get("OneTimePatrolParamCap")).get("patrolList"));
        Map<?, ?> points = map(list.get("oneTimePatrolParam"));
        var limits = new Limits(number(points, "@minSize"), number(points, "@size"),
                number(map(points.get("seqSpeed")), "@min"), number(map(points.get("seqSpeed")), "@max"),
                number(map(points.get("delay")), "@min"), number(map(points.get("delay")), "@max"),
                number(map(points.get("presetID")), "@max"));
        Map<?, ?> current = json(client.request(connection, "GET", path(connection, "OneTimePatrolParam?format=json"), null));
        List<?> routes = list(current.get("patrolList"));
        if (routes.isEmpty()) throw exception(VIDEO_MEDIA_FAILED);
        Map<?, ?> route = map(routes.getFirst());
        List<Point> sequence = list(route.get("oneTimePatrolParam")).stream().map(raw -> {
            var value = map(raw);
            return new Point(number(value, "presetID"), number(value, "seqSpeed"), number(value, "delay"));
        }).toList();
        return new State(presets, sequence, number(route, "patrolID"), limits,
                Map.of("presets", true, "patrol", true, "autoFocus", connection.isAutoFocusVerified(),
                        "calibration", connection.isCalibrationVerified(), "presetNaming", presetNaming(connection)));
    }

    public void action(Long channelId, String action) {
        var connection = connection(channelId);
        if ("auto-focus".equals(action) && connection.isAutoFocusVerified())
            accept(client.request(connection, "PUT", path(connection, "onepushfoucs/start"), null));
        else if ("calibration".equals(action) && connection.isCalibrationVerified())
            accept(client.request(connection, "PUT", "/ISAPI/PTZCtrl/PTZSelfCheck?format=json", JsonUtils.toJsonString(Map.of("channelID", connection.getChannel()))));
        else throw exception(VIDEO_OPERATION_UNSUPPORTED);
    }

    /** 预置位目录沿已注册国标设备返回，不依赖厂商HTTP目录。 */
    public List<Preset> presets(Long channelId) {
        channels.getChannel(channelId);
        var response = await(runtime.presetQuery(channelId));
        return response.getRecords().stream().map(value -> {
            int id = Integer.parseInt(String.valueOf(value.get("PresetID")));
            String name = Objects.toString(value.get("PresetName"), "");
            return new Preset(id, name.isBlank() ? "位置" + id : name);
        }).toList();
    }
    private boolean presetNaming(CameraConnection connection) {
        return "true".equals(text(xml(client.request(connection, "GET", path(connection, "capabilities"), null)), "presetNameSupport"));
    }

    public void savePreset(Long channelId, int id, String name) {
        if (id < 1 || id > 300 || name == null || name.isBlank() || name.length() > 32) throw exception(INVALID_ARGUMENT);
        if (!properties.getCameraConnections().containsKey(channelId)) {
            if (!Boolean.TRUE.equals(state(channelId).features().get("presets"))) throw exception(VIDEO_OPERATION_UNSUPPORTED);
            if (id > 255) throw exception(INVALID_ARGUMENT);
            saveGbPreset(channelId, id);
            return;
        }
        var connection = connection(channelId);
        if (!presetNaming(connection)) {
            saveGbPreset(channelId, id);
            return;
        }
        accept(client.request(connection, "PUT", path(connection, "presets/" + id),
                "<PTZPreset version=\"2.0\" xmlns=\"http://www.hikvision.com/ver20/XMLSchema\"><id>" + id
                + "</id><presetName>" + escape(name) + "</presetName></PTZPreset>"));
    }

    public void preset(Long channelId, int id, boolean delete) {
        if (!properties.getCameraConnections().containsKey(channelId)
                && !Boolean.TRUE.equals(state(channelId).features().get("presets"))) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        if (presets(channelId).stream().noneMatch(item -> item.id() == id)) throw exception(INVALID_ARGUMENT);
        await(runtime.frontEndControl(new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoPtzReqVO()
                .setChannelId(channelId).setCommand(delete ? "PRESET_DELETE" : "PRESET_CALL").setPresetId(id)));
        if (delete && presets(channelId).stream().anyMatch(item -> item.id() == id)) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
    }

    private void saveGbPreset(Long channelId, int id) {
        await(runtime.frontEndControl(new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoPtzReqVO()
                .setChannelId(channelId).setCommand("PRESET_SET").setPresetId(id)));
        if (presets(channelId).stream().noneMatch(preset -> preset.id() == id)) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
    }

    private com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO await(
            com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO task) {
        long deadline = System.currentTimeMillis() + 8000;
        while (!"SUCCEEDED".equals(task.getState())) {
            if ("FAILED".equals(task.getState()) || System.currentTimeMillis() >= deadline) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            try { Thread.sleep(100); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw exception(VIDEO_RUNTIME_UNAVAILABLE); }
            task = runtime.task(task.getRequestId());
        }
        return task;
    }

    public void savePatrol(Long channelId, List<Point> points) {
        var state = state(channelId);
        if (!Boolean.TRUE.equals(state.features().get("patrol"))) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        var limit = state.limits();
        if (points == null || points.size() < limit.minPoints() || points.size() > limit.maxPoints()) throw exception(INVALID_ARGUMENT);
        Set<Integer> available = new HashSet<>();
        state.presets().forEach(preset -> available.add(preset.id()));
        for (var point : points) if (point == null || !available.contains(point.presetId()) || point.presetId() > limit.maxPreset()
                || point.speed() < limit.minSpeed() || point.speed() > limit.maxSpeed()
                || point.delaySeconds() < limit.minDelay() || point.delaySeconds() > limit.maxDelay()) throw exception(INVALID_ARGUMENT);
        var sequence = points.stream().map(point -> Map.of("presetID", point.presetId(), "seqSpeed", point.speed(), "delay", point.delaySeconds())).toList();
        var connection = connection(channelId);
        accept(client.request(connection, "PUT", path(connection, "OneTimePatrolParam?format=json"),
                JsonUtils.toJsonString(Map.of("patrolList", List.of(Map.of("patrolID", state.patrolId(), "oneTimePatrolParam", sequence))))));
    }

    public void patrol(Long channelId, boolean start) {
        var state = state(channelId);
        if (!Boolean.TRUE.equals(state.features().get("patrol"))) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        if (start && state.patrol().size() < state.limits().minPoints()) throw exception(INVALID_ARGUMENT);
        var connection = connection(channelId);
        accept(client.request(connection, "PUT", path(connection, (start ? "Start" : "Stop") + "OneTimePatrol?format=json"),
                JsonUtils.toJsonString(Map.of("patrolID", state.patrolId()))));
    }

    private CameraConnection connection(Long channelId) {
        channels.getChannel(channelId);
        var value = properties.getCameraConnections().get(channelId);
        if (!properties.isEnabled() || properties.getDisabledTenants().contains(TenantContextHolder.getRequiredTenantId())
                || value == null || !Objects.equals(value.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        return value;
    }
    private static String path(CameraConnection connection, String suffix) {
        if (connection.getChannel() < 1 || connection.getChannel() > 256) throw exception(INVALID_ARGUMENT);
        return "/ISAPI/PTZCtrl/channels/" + connection.getChannel() + "/" + suffix;
    }
    private static void accept(String response) {
        if (response.trim().startsWith("{")) {
            Object code = json(response).get("statusCode");
            if (!(code instanceof Number n) || n.intValue() != 1) throw exception(VIDEO_MEDIA_FAILED);
        } else if (!"1".equals(text(xml(response), "statusCode"))) throw exception(VIDEO_MEDIA_FAILED);
    }
    private static Element xml(String response) {
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new InputSource(new StringReader(response))).getDocumentElement();
        } catch (Exception ex) { throw exception(VIDEO_MEDIA_FAILED); }
    }
    private static String text(Element root, String tag) {
        var values = root.getElementsByTagNameNS("*", tag);
        return values.getLength() == 0 ? "" : values.item(0).getTextContent();
    }
    private static String escape(String value) { return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
    private static Map<?, ?> json(String text) { return JsonUtils.parseObject(text, Map.class); }
    private static Map<?, ?> map(Object value) { if (value instanceof Map<?, ?> map) return map; throw exception(VIDEO_MEDIA_FAILED); }
    private static List<?> list(Object value) { if (value instanceof List<?> list) return list; throw exception(VIDEO_MEDIA_FAILED); }
    private static int number(Map<?, ?> map, String key) { if (map.get(key) instanceof Number n) return n.intValue(); throw exception(VIDEO_MEDIA_FAILED); }
}
