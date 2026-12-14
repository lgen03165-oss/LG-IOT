package com.mlr.module.iot.service.video.runtime;

import com.mlr.module.iot.core.messagebus.core.IotMessageBus;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 视频事件外发。
 *
 * <p>WVP 用一组 Redis 频道把告警、位置、设备状态推给外部系统。Hub 不另起 Redis 频道，
 * 统一走平台自己的消息总线：一个主题、一种消息格式，订阅方按 type 分流。
 *
 * <p>外发失败不影响本地写入——本地记录是事实，外发只是通知。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class VideoEventPublisher {

    /** 视频事件主题；外部系统订阅它即可拿到告警、位置、状态与目录变化。 */
    public static final String TOPIC = "iot_video_event";

    private final VideoRuntimeProperties properties;
    private final IotMessageBus bus;

    /** 设备或通道上线离线。 */
    public void online(Long tenantId, Long deviceId, Long channelId, boolean online) {
        publish("STATE", tenantId, deviceId, channelId, Map.of("online", online));
    }

    /** 告警。 */
    public void alarm(Long tenantId, Long deviceId, Long channelId, Map<String, String> payload) {
        publish("ALARM", tenantId, deviceId, channelId, payload);
    }

    /** 移动位置。 */
    public void position(Long tenantId, Long deviceId, Long channelId, Map<String, String> payload) {
        publish("POSITION", tenantId, deviceId, channelId, payload);
    }

    /** 目录变化：新增、更新、删除通道。 */
    public void catalog(Long tenantId, Long deviceId, Long channelId, String event) {
        publish("CATALOG", tenantId, deviceId, channelId, Map.of("event", event == null ? "" : event));
    }

    private void publish(String type, Long tenantId, Long deviceId, Long channelId, Map<String, ?> payload) {
        if (!properties.isEventPublishEnabled()) return;
        try {
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("type", type);
            message.put("tenantId", tenantId);
            message.put("deviceId", deviceId);
            message.put("channelId", channelId);
            message.put("timestamp", System.currentTimeMillis());
            message.put("payload", payload);
            bus.post(TOPIC, message);
        } catch (RuntimeException ex) {
            log.warn("[publish][视频事件{}外发失败，本地记录不受影响]", type);
        }
    }
}
