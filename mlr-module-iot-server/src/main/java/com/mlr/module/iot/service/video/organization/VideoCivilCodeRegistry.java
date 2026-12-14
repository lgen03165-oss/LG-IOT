package com.mlr.module.iot.service.video.organization;

import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;

import lombok.extern.slf4j.Slf4j;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 行政区划对照表。
 *
 * <p>设备上报的目录里只带行政区划编码，不带名称。没有这张表，平台按编码补建出来的区划节点
 * 名字就只能是编码本身——树上显示一串「340102」，运营看不出那是哪儿。
 *
 * <p>数据来自配置的 CSV 文件（{@code code,name,parentCode}，首行是表头），平台不内置全国区划数据：
 * 区划会调整，内置一份就等于埋一个迟早过期的副本。没配文件时只是区划节点没有名称，
 * 其余功能不受影响，所以这里只告警、不拦启动。
 */
@Component
@Slf4j
public class VideoCivilCodeRegistry {

    private final VideoRuntimeProperties properties;

    /** 编码到名称；未配置文件时为空表。 */
    private volatile Map<String, String> names = Map.of();

    public VideoCivilCodeRegistry(VideoRuntimeProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    public void load() {
        String location = properties.getCivilCodeFile();
        if (location == null || location.isBlank()) {
            log.info("[load][未配置行政区划对照表，区划节点将以编码作为名称]");
            names = Map.of();
            return;
        }
        try (InputStream input = open(location)) {
            if (input == null) {
                log.warn("[load][行政区划对照表{}不存在，区划节点将以编码作为名称]", location);
                names = Map.of();
                return;
            }
            Map<String, String> parsed = new LinkedHashMap<>();
            try (BufferedReader reader =
                    new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                String line;
                boolean header = true;
                while ((line = reader.readLine()) != null) {
                    if (header) {
                        header = false;
                        continue;
                    }
                    String[] columns = line.split(",");
                    if (columns.length < 2) continue;
                    String code = columns[0].trim();
                    String name = columns[1].trim();
                    if (code.matches("[0-9]{2,8}") && !name.isEmpty()) parsed.put(code, name);
                }
            }
            names = Collections.unmodifiableMap(parsed);
            log.info("[load][行政区划对照表加载{}条]", parsed.size());
        } catch (Exception ex) {
            // 对照表读坏了不该让服务起不来：没有名称只影响显示，拦启动影响的是全部视频功能。
            names = Map.of();
            log.warn("[load][行政区划对照表{}读取失败，区划节点将以编码作为名称]", location, ex);
        }
    }

    /**
     * 区划编码对应的名称。
     *
     * @return 对照表里没有时返回编码本身，调用方不必判空
     */
    public String name(String code) {
        if (code == null) return null;
        return names.getOrDefault(code, code);
    }

    /** 当前加载的条目数，运维用来确认对照表是否真的生效。 */
    public int size() {
        return names.size();
    }

    private InputStream open(String location) throws Exception {
        if (location.startsWith("classpath:")) {
            ClassPathResource resource = new ClassPathResource(location.substring("classpath:".length()));
            return resource.exists() ? resource.getInputStream() : null;
        }
        Path path = Path.of(location);
        return Files.exists(path) ? Files.newInputStream(path) : null;
    }
}
