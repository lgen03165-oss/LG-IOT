package com.mlr.module.iot.core.video;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/** 在 Spring 读取 YAML 后，将 WVP 的三段配置接到现有国标网关和视频运行服务。 */
public class WvpVideoEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String SIP = "mlr.iot.gateway.gb28181.";
    private static final String VIDEO = "mlr.iot.video.";
    private static final String NODE = VIDEO + "media-nodes[0].";

    @Override
    public int getOrder() {
        return LOWEST_PRECEDENCE;
    }

    /** 只在提供 WVP 配置时补齐属性，允许已有部署继续显式使用原有 IoT 属性。 */
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.containsProperty("sip.id") && !environment.containsProperty("media.id")
                && !environment.containsProperty("sip.enabled") && !environment.containsProperty("media.enabled")) {
            return;
        }
        boolean sipEnabled = environment.getProperty("sip.enabled", Boolean.class, environment.containsProperty("sip.id"));
        boolean mediaEnabled = environment.getProperty("media.enabled", Boolean.class, environment.containsProperty("media.id"));
        Map<String, Object> mapped = new LinkedHashMap<>();
        mapped.put(SIP + "enabled", sipEnabled);
        mapped.put(VIDEO + "enabled", mediaEnabled);
        if (sipEnabled && !mediaEnabled) {
            throw new IllegalArgumentException("开启 SIP 时须配置可用的 media 节点");
        }
        if (sipEnabled || mediaEnabled) {
            String internal = required(environment, "mlr.security.internal-auth.secret");
            // 两端使用既有集群密钥分别派生视频 RPC 与回调密钥，避免复用设备或媒体认证口令。
            String rpc = derive(internal, "mlr-iot-video-rpc");
            mapped.put(SIP + "rpc-secret", rpc);
            mapped.put(VIDEO + "gateway-secret", rpc);
            mapped.put(VIDEO + "hook-secret", derive(internal, "mlr-iot-video-hook"));
        }
        if (sipEnabled) {
            mapSip(environment, mapped);
        }
        if (mediaEnabled) {
            mapMedia(environment, mapped);
        }
        environment.getPropertySources().addLast(new MapPropertySource("wvpVideoConfiguration", mapped));
    }

    private static void mapSip(ConfigurableEnvironment environment, Map<String, Object> mapped) {
        String id = required(environment, "sip.id");
        String domain = required(environment, "sip.domain");
        if (!id.matches("[0-9]{20}") || !domain.matches("[0-9]{10}")) {
            throw new IllegalArgumentException("sip.id 须为 20 位国标编号，sip.domain 须为 10 位国标域");
        }
        mapped.put(SIP + "server-id", id);
        mapped.put(SIP + "realm", domain);
        mapped.put(VIDEO + "realm", domain);
        mapped.put(SIP + "port", environment.getProperty("sip.port", Integer.class, 8116));
        mapped.put(SIP + "bind-address", environment.getProperty("sip.bind-address", "0.0.0.0"));
        mapped.put(SIP + "advertised-address", environment.getProperty("sip.ip",
                environment.getProperty("mlr.deployment.bind-address", "127.0.0.1")));
        String password = environment.getProperty("sip.password", "");
        mapped.put(VIDEO + "public-sip-password", password);
        // 沿用 WVP：有公共密码时，未建档设备也可以通过摘要鉴权后注册。
        mapped.put(VIDEO + "auto-register-enabled", !password.isBlank());
        mapped.put(VIDEO + "tenant-from-gb-code", false);
        mapped.put(VIDEO + "store-sip-alarm", environment.getProperty("sip.alarm", Boolean.class, false));
        mapped.put(SIP + "disable-date-header",
                environment.getProperty("user-settings.disable-date-header", Boolean.class, false));
    }

    private static void mapMedia(ConfigurableEnvironment environment, Map<String, Object> mapped) {
        String node = required(environment, "media.id");
        String ip = required(environment, "media.ip");
        int httpPort = environment.getProperty("media.http-port", Integer.class, 80);
        String hookIp = environment.getProperty("media.hook-ip",
                environment.getProperty("mlr.deployment.bind-address", "127.0.0.1"));
        int hookPort = environment.getProperty("mlr.deployment.http-port", Integer.class,
                environment.getProperty("server.port", Integer.class, 48083));
        mapped.put(VIDEO + "hook-base-url", URI.create("http://" + hookIp + ":" + hookPort).toString());
        mapped.put(NODE + "node-code", node);
        mapped.put(NODE + "name", node);
        mapped.put(NODE + "api-host", environment.getProperty("media.api-ip", ip));
        mapped.put(NODE + "api-port", environment.getProperty("media.api-port", Integer.class, httpPort));
        mapped.put(NODE + "http-port", httpPort);
        mapped.put(NODE + "stream-host", environment.getProperty("media.stream-ip", ip));
        // 公网 HTTPS 媒体入口和内网 ZLM API 各自配置。只有接通对应协议时才发布地址。
        copy(environment, mapped, "media.https-port", NODE + "https-port");
        copy(environment, mapped, "media.rtc-port", NODE + "rtc-port");
        copy(environment, mapped, "media.rtcs-port", NODE + "rtcs-port");
        mapped.put(NODE + "sdp-host", environment.getProperty("media.sdp-ip", ip));
        mapped.put(NODE + "hook-host", hookIp);
        mapped.put(NODE + "secret", required(environment, "media.secret"));
        mapped.put(NODE + "default-node", true);
        mapped.put(NODE + "rtp-enabled", environment.getProperty("media.rtp.enable", Boolean.class, true));
        String suffix = environment.getProperty("media.transcode-suffix", "");
        if (!suffix.isBlank()) {
            // WVP 在原流名与转码后缀之间加下划线，转码进程在 ZLM 本机取流。
            mapped.put(NODE + "transcode-suffix", suffix.startsWith("_") ? suffix : "_" + suffix);
            mapped.put(NODE + "rtsp-port", environment.getProperty("media.rtsp-port", Integer.class, 554));
            mapped.put(NODE + "rtmp-port", environment.getProperty("media.rtmp-port", Integer.class, 1935));
        }
        mapRange(environment, mapped, "media.rtp.port-range", NODE + "rtp-port-range");
        mapRange(environment, mapped, "media.rtp.send-port-range", NODE + "send-rtp-port-range");
        copy(environment, mapped, "user-settings.record-push-live", VIDEO + "record-push-live");
        copy(environment, mapped, "user-settings.record-sip", VIDEO + "record-sip");
        copy(environment, mapped, "user-settings.auto-apply-play", VIDEO + "auto-apply-play");
        copy(environment, mapped, "user-settings.stream-on-demand", VIDEO + "stream-on-demand");
        long timeout = environment.getProperty("user-settings.play-timeout", Long.class, 30_000L);
        if (timeout < 1 || timeout > 180_000) {
            throw new IllegalArgumentException("user-settings.play-timeout 须在 1 到 180000 毫秒之间");
        }
        mapped.put(VIDEO + "operation-timeout-seconds", Math.ceilDiv(timeout, 1000L));
    }

    private static void copy(ConfigurableEnvironment environment, Map<String, Object> target, String from, String to) {
        String value = environment.getProperty(from);
        if (value != null && !value.isBlank()) {
            target.put(to, value);
        }
    }

    private static void mapRange(ConfigurableEnvironment environment, Map<String, Object> target, String from, String to) {
        String value = environment.getProperty(from);
        if (value != null && !value.isBlank()) {
            // WVP 用逗号表示 RTP 区间，节点档案统一使用连字符。
            target.put(to, value.strip().replaceFirst("\\s*,\\s*", "-"));
        }
    }

    private static String required(ConfigurableEnvironment environment, String name) {
        String value = environment.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("视频配置缺少 " + name);
        }
        return value;
    }

    private static String derive(String secret, String purpose) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalArgumentException("启用视频需要至少 32 字节的 IoT 内部签名密钥");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(bytes, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(purpose.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("生成 IoT 视频认证密钥失败", ex);
        }
    }
}
