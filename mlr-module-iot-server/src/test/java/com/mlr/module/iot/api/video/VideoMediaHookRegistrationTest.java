package com.mlr.module.iot.api.video;

import static org.junit.jupiter.api.Assertions.*;

import com.mlr.module.iot.service.video.runtime.VideoZlmClient;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.PostMapping;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 媒体回调登记对账。
 *
 * <p>回调接口写在平台这边，媒体节点却要被告知往哪里回调。两边各自都对、合在一起仍然不通——
 * 实现了接口但没有登记，节点根本不会来调；登记了却没有接口，节点每次回调都拿到 404。
 * 这类断裂在单个类的测试里看不出来，只能靠两边对账。
 */
class VideoMediaHookRegistrationTest {

    /** 平台实现的回调端点，取自控制器上的路径注解。 */
    private Set<String> implemented() {
        return java.util.Arrays.stream(VideoMediaHookApi.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(PostMapping.class))
                .filter(java.util.Objects::nonNull)
                .flatMap(mapping -> java.util.Arrays.stream(mapping.value()))
                .map(path -> path.startsWith("/") ? path.substring(1) : path)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** 每个接口必须有登记策略；文件鉴权由运维显式启用，不能自动扩大节点范围。 */
    @Test
    void everyImplementedHookIsRegisteredOnTheMediaServer() {
        Set<String> missing = new TreeSet<>(implemented());
        missing.removeAll(VideoZlmClient.REQUIRED_HOOKS);
        missing.removeAll(VideoZlmClient.EXPLICIT_HOOKS);
        assertEquals(Set.of("on_http_access"), VideoZlmClient.EXPLICIT_HOOKS);
        assertTrue(java.util.Collections.disjoint(VideoZlmClient.REQUIRED_HOOKS, VideoZlmClient.EXPLICIT_HOOKS));
        assertTrue(missing.isEmpty(), "实现了但没有向媒体节点登记的回调：" + missing);
    }

    /** 反过来也要成立：登记了却没有接口，节点每次回调都打在 404 上。 */
    @Test
    void everyRegisteredHookHasAnEndpoint() {
        Set<String> absent = new TreeSet<>(VideoZlmClient.REQUIRED_HOOKS);
        absent.addAll(VideoZlmClient.EXPLICIT_HOOKS);
        absent.removeAll(implemented());
        assertTrue(absent.isEmpty(), "登记了却没有实现的回调：" + absent);
    }
}
