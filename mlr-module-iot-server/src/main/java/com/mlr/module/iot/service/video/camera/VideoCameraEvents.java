package com.mlr.module.iot.service.video.camera;

import com.mlr.module.iot.service.video.alarm.VideoAlarmService;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
import javax.xml.parsers.DocumentBuilderFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.xml.sax.InputSource;

/** 已登记摄像头的Digest事件长连接；沿原视频告警入库与抓图，不根据VMD名称推断人车。 */
@Component
@Slf4j
@RequiredArgsConstructor
public class VideoCameraEvents {
    private final VideoRuntimeProperties properties;
    private final VideoCameraClient client;
    private final VideoChannelService channels;
    private final VideoAlarmService alarms;
    private final Map<Long, InputStream> streams = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService closer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "camera-event-timeout"); t.setDaemon(true); return t;
    });
    private volatile boolean closed;

    @PostConstruct void start() {
        if (!properties.isEnabled()) return;
        properties.getCameraConnections().forEach((id, connection) -> {
            if (connection.isEventsEnabled() && connection.getTenantId() != null && !properties.getDisabledTenants().contains(connection.getTenantId()))
                workers.submit(() -> receive(id, connection));
        });
    }
    private void receive(Long id, VideoRuntimeProperties.CameraConnection connection) {
        while (!closed) {
            try (InputStream input = client.open(connection, "GET", "/ISAPI/Event/notification/alertStream", null)) {
                streams.put(id, input);
                // 同一连接最多保持一分钟，限制断网和无心跳时的读等待；正常重连继续接收。
                var timeout = closer.schedule(() -> close(input), 60, TimeUnit.SECONDS);
                try {
                    var reader = new java.io.InputStreamReader(input, StandardCharsets.UTF_8);
                    char[] chars = new char[4096]; StringBuilder buffer = new StringBuilder(); int count;
                    while (!closed && (count = reader.read(chars)) != -1) {
                        buffer.append(chars, 0, count);
                        int begin, end;
                        while ((begin = buffer.indexOf("<EventNotificationAlert")) >= 0 && (end = buffer.indexOf("</EventNotificationAlert>", begin)) >= 0) {
                            end += "</EventNotificationAlert>".length();
                            String event = buffer.substring(begin, end); buffer.delete(0, end);
                            if (event.length() <= 65536) accept(id, connection, event);
                        }
                        if (buffer.length() > 65536) buffer.setLength(0);
                    }
                } finally { timeout.cancel(false); streams.remove(id, input); }
            } catch (Exception ex) {
                if (!closed) log.warn("[cameraEvents][通道{}识别事件连接中断，稍后重连]", id);
            }
            if (!closed) try { Thread.sleep(1000); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); return; }
        }
    }
    void accept(Long id, VideoRuntimeProperties.CameraConnection connection, String event) {
        Map<String, String> fields = parse(event, connection.getChannel());
        if (fields.isEmpty()) return;
        VideoRuntimeActor.run(connection.getTenantId(), () -> {
            var channel = channels.getChannel(id);
            fields.put("DeviceID", channel.getSourceChannelId());
            alarms.recordDeviceAlarm(channel.getDeviceId(), id, channel.getSourceChannelId(), fields);
            return null;
        });
    }
    static Map<String, String> parse(String event, int channel) {
        try {
            var factory = DocumentBuilderFactory.newInstance(); factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false); factory.setExpandEntityReferences(false);
            var root = factory.newDocumentBuilder().parse(new InputSource(new StringReader(event))).getDocumentElement();
            java.util.function.Function<String, String> text = tag -> {
                var nodes = root.getElementsByTagNameNS("*", tag); return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent().trim();
            };
            if (!"active".equals(text.apply("eventState")) || !String.valueOf(channel).equals(text.apply("channelID"))) return Map.of();
            Set<String> targets = new LinkedHashSet<>();
            for (String tag : List.of("targetType", "detectionTarget")) for (String value : text.apply(tag).split(",")) {
                if ("human".equals(value.trim())) targets.add("PERSON");
                if ("vehicle".equals(value.trim())) targets.add("VEHICLE");
            }
            if (targets.isEmpty()) return Map.of();
            OffsetDateTime.parse(text.apply("dateTime"));
            var result = new LinkedHashMap<String, String>();
            result.put("AlarmTime", text.apply("dateTime")); result.put("AlarmMethod", "5");
            result.put("AlarmDescription", targets.size() == 2 ? "检测到人员和车辆移动" : targets.contains("PERSON") ? "有人移动" : "车辆移动");
            result.put("targetType", targets.size() == 1 ? targets.iterator().next() : "PERSON,VEHICLE");
            result.put("deviceEventType", text.apply("eventType")); result.put("deviceEvent", event);
            result.put("deviceEventSource", "ISAPI");
            return result;
        } catch (Exception ex) { return Map.of(); }
    }
    private static void close(InputStream input) { try { input.close(); } catch (Exception ignored) {} }
    @PreDestroy void stop() { closed = true; streams.values().forEach(VideoCameraEvents::close); workers.shutdownNow(); closer.shutdownNow(); }
}
