package com.mlr.module.iot.core.biz;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** 发布前与监听启动时复用同一组路由约束，避免匹配顺序决定设备身份。 */
public final class IotAccessRoutes {
    private final Map<String, TreeMap<String, String>> hosts = new HashMap<>();
    private final Map<String, String> links = new HashMap<>();
    private final Set<String> stations = new HashSet<>();

    /** 同一链路的协议、来源和前缀必须一致；同一来源的不同前缀不可相互包含。 */
    public void register(String host, String prefix, boolean strip, String link, String digest,
                         boolean push, int station) {
        String key = prefix == null ? "" : prefix;
        if (!key.matches("(?:[0-9A-F]{2}){0,64}") || (strip && key.isEmpty())) {
            throw new IllegalArgumentException("注册包或首包报文头无效");
        }
        String route = host + "/" + key + "/" + strip + "/" + digest + "/" + push;
        String previous = links.putIfAbsent(link, route);
        if ((previous != null && !previous.equals(route)) || !stations.add(link + "/" + (push ? 0 : station))) {
            throw new IllegalArgumentException("链路的来源、协议或站号冲突，主动上报链路仅允许绑定一台设备");
        }
        if (previous != null) {
            return;
        }
        TreeMap<String, String> index = hosts.computeIfAbsent(host, ignored -> new TreeMap<>());
        String lower = index.floorKey(key);
        String higher = index.ceilingKey(key);
        if ((lower != null && key.startsWith(lower)) || (higher != null && higher.startsWith(key))) {
            throw new IllegalArgumentException("同一来源存在重叠的首包前缀或多个未区分的链路");
        }
        index.put(key, link);
    }
}
