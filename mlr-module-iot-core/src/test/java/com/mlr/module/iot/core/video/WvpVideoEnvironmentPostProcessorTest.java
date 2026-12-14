package com.mlr.module.iot.core.video;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** 验证未加引号的国标编号不会丢位，并区分 ZLM 内网 API 和对外播放端口。 */
class WvpVideoEnvironmentPostProcessorTest {

    @Test
    void readsWvpYamlWithoutDuplicatingTheConfiguration() throws IOException {
        var env = new MockEnvironment().withProperty("mlr.security.internal-auth.secret", "a".repeat(36));
        var yaml = new ByteArrayResource("""
                sip:
                  id: 41010500002000000001
                  domain: 4101050000
                  port: 8116
                  password: 12345678
                  alarm: false
                media:
                  id: local-node
                  ip: 192.0.2.10
                  api-ip: 192.0.2.11
                  api-port: 8080
                  http-port: 28080
                  stream-ip: video.example.test
                  https-port: 19443
                  hook-ip: 192.0.2.12
                  secret: test-zlm-secret
                  transcode-suffix: mobile
                  rtp:
                    enable: true
                    port-range: 30000,30500
                    send-port-range: 31000,31500
                user-settings:
                  play-timeout: 180000
                  auto-apply-play: true
                  record-push-live: false
                  record-sip: false
                  stream-on-demand: true
                  disable-date-header: true
                """.getBytes(StandardCharsets.UTF_8));
        for (var source : new YamlPropertySourceLoader().load("wvp", yaml)) {
            env.getPropertySources().addLast(source);
        }
        new WvpVideoEnvironmentPostProcessor().postProcessEnvironment(env, null);

        String sip = "mlr.iot.gateway.gb28181.";
        String video = "mlr.iot.video.";
        String node = video + "media-nodes[0].";
        assertEquals("41010500002000000001", env.getProperty(sip + "server-id"));
        assertEquals("4101050000", env.getProperty(video + "realm"));
        assertEquals("12345678", env.getProperty(video + "public-sip-password"));
        assertTrue(env.getProperty(video + "auto-register-enabled", Boolean.class, false));
        assertFalse(env.getProperty(video + "store-sip-alarm", Boolean.class, true));
        assertTrue(env.getProperty(sip + "disable-date-header", Boolean.class, false));
        assertEquals(env.getProperty(sip + "rpc-secret"), env.getProperty(video + "gateway-secret"));
        assertNotEquals(env.getProperty(sip + "rpc-secret"), env.getProperty(video + "hook-secret"));
        assertEquals("192.0.2.11", env.getProperty(node + "api-host"));
        assertEquals("8080", env.getProperty(node + "api-port"));
        assertEquals("video.example.test", env.getProperty(node + "stream-host"));
        assertEquals("192.0.2.10", env.getProperty(node + "sdp-host"));
        assertEquals("28080", env.getProperty(node + "http-port"));
        assertEquals("19443", env.getProperty(node + "https-port"));
        assertNull(env.getProperty(node + "rtc-port"));
        assertNull(env.getProperty(node + "rtcs-port"));
        assertEquals("http://192.0.2.12:48083", env.getProperty(video + "hook-base-url"));
        assertEquals("30000-30500", env.getProperty(node + "rtp-port-range"));
        assertEquals("31000-31500", env.getProperty(node + "send-rtp-port-range"));
        assertEquals("_mobile", env.getProperty(node + "transcode-suffix"));
        assertEquals("180", env.getProperty(video + "operation-timeout-seconds"));
    }
}
