package com.mlr.module.iot.gateway.protocol.gb28181;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.video.*;
import com.mlr.module.iot.core.messagebus.core.*;
import com.mlr.module.iot.gateway.config.IotGatewayProperties;
import com.mlr.module.iot.gateway.config.IotRpcSignatureInterceptor;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

/** 视频接入生命周期：复用网关 RPC 地址、消息总线和独立短效可信令牌。 */
@Component
@ConditionalOnProperty(prefix = "mlr.iot.gateway.gb28181", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(Gb28181Properties.class)
public class Gb28181Gateway implements VideoSipBackend, IotMessageSubscriber<VideoSipCommand> {
    private final Gb28181Properties properties;
    private final IotMessageBus bus;
    private final RestTemplate client;
    private GbSipEngine engine;
    private volatile boolean closed = true;
    public Gb28181Gateway(Gb28181Properties properties, IotGatewayProperties gateway, IotMessageBus bus,
                          IotRpcSignatureInterceptor rpcSignatureInterceptor) {
        this.properties = properties; this.bus = bus;
        // 网关令牌证明「是哪个视频网关」，集群签名证明「是集群成员」；两者都要，后者让服务端 ENFORCE 后仍可调用。
        client = new RestTemplateBuilder().rootUri(gateway.getRpc().getUrl()).connectTimeout(gateway.getRpc().getConnectTimeout())
                .readTimeout(gateway.getRpc().getReadTimeout()).additionalInterceptors(rpcSignatureInterceptor).build();
    }
    @PostConstruct public void initialize() throws Exception {
        VideoGatewayTokenUtils.create(properties.getGatewayId(), properties.getRpcSecret());
        engine = new GbSipEngine(properties, this); engine.start(); closed = false;
        try { bus.register(this); bus.register(platformCommands); } catch (RuntimeException ex) { destroy(); throw ex; }
    }
    private <T> T post(String path, Object body, ParameterizedTypeReference<CommonResult<T>> type) {
        HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(VideoGatewayTokenUtils.create(properties.getGatewayId(), properties.getRpcSecret()));
        CommonResult<T> result = client.exchange("/rpc-api/iot/video/" + path, HttpMethod.POST, new HttpEntity<>(body, headers), type).getBody();
        if (result == null) throw new IllegalStateException(ErrorCodeConstants.GB28181_GATEWAY_POST_MESSAGE);
        return result.getCheckedData();
    }
    @Override public VideoDeviceCredentials authenticate(VideoSipAuthenticate request) { return post("authenticate", request, new ParameterizedTypeReference<>() { }); }
    @Override public java.util.List<VideoDeviceCredentials> restoreRegistrations() {
        return post("registrations", properties.getGatewayId(), new ParameterizedTypeReference<>() { });
    }
    @Override public VideoPlatformDigest platformDigest(VideoPlatformDigest request) {
        return post("platform-digest", request, new ParameterizedTypeReference<>() { });
    }
    @Override public void platformEvent(VideoPlatformEvent event) {
        Boolean accepted = post("platform-event", event, new ParameterizedTypeReference<>() { });
        if (!Boolean.TRUE.equals(accepted)) throw new IllegalStateException(ErrorCodeConstants.GB28181_GATEWAY_PLATFORM_EVENT_MESSAGE);
    }
    @Override public void event(VideoGatewayEvent event) {
        Boolean accepted = post("event", event, new ParameterizedTypeReference<>() { });
        if (!Boolean.TRUE.equals(accepted)) throw new IllegalStateException(ErrorCodeConstants.GB28181_GATEWAY_EVENT_MESSAGE);
    }
    @Override public String getTopic() { return VideoGatewayTokenUtils.commandTopic(properties.getGatewayId()); }
    @Override public String getGroup() { return "iot_video_" + properties.getGatewayId(); }
    @Override public void onMessage(VideoSipCommand command) { if (!closed) engine.command(command); }

    /** 级联命令与设备命令分主题下发，避免一类命令的反序列化失败影响另一类。 */
    private final class PlatformCommands implements IotMessageSubscriber<VideoPlatformCommand> {
        @Override public String getTopic() { return VideoGatewayTokenUtils.platformCommandTopic(properties.getGatewayId()); }
        @Override public String getGroup() { return "iot_video_platform_" + properties.getGatewayId(); }
        @Override public void onMessage(VideoPlatformCommand command) { if (!closed) engine.platformCommand(command); }
    }

    private final PlatformCommands platformCommands = new PlatformCommands();

    @PreDestroy public void destroy() {
        closed = true;
        bus.unregister(this);
        bus.unregister(platformCommands);
        if (engine != null) engine.close();
    }
}
