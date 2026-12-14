package com.mlr.module.iot.service.video.record;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 录像助手接口白名单。
 *
 * <p>这条守护的由来：平台这边把助手接口路径写错，不会有任何编译错误、单元测试也全绿，
 * 只有真实环境才 404——而那时用的人只会看到"打包下载失败"，查不到是路径写错了。
 *
 * <p>助手对外只有下面三个接口。**加新路径之前先确认助手真有这个接口**，
 * 不要照着"应该有个 merge 吧"的直觉写。
 */
class VideoRecordAssistEndpointTest {

    /** 录像助手实际提供的接口，取自它与 WVP 的对接实现。 */
    private static final Set<String> ASSIST_ENDPOINTS = Set.of(
            "/api/record/info",
            "/api/record/file/download/task/add",
            "/api/record/file/download/task/list");

    private static final Pattern PATH = Pattern.compile("\"(/api/[A-Za-z0-9/_-]+)\"");

    @Test
    void clientOnlyCallsEndpointsTheAssistantActuallyHas() throws IOException {
        Path source = Path.of("src/main/java/com/mlr/module/iot/service/video/record",
                "VideoRecordAssistClient.java");
        assertTrue(Files.exists(source), "找不到录像助手客户端源码：" + source.toAbsolutePath());
        String text = Files.readString(source, StandardCharsets.UTF_8);

        Set<String> used = new TreeSet<>();
        Matcher matcher = PATH.matcher(text);
        while (matcher.find()) used.add(matcher.group(1));

        assertFalse(used.isEmpty(), "没有解析到任何助手接口路径，正则或文件结构变了");
        Set<String> unknown = new TreeSet<>(used);
        unknown.removeAll(ASSIST_ENDPOINTS);
        assertTrue(unknown.isEmpty(), "调用了录像助手没有的接口，真实环境会 404：" + unknown);
    }
}
