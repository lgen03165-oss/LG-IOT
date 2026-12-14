package com.mlr.module.iot.service.video.record;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;

import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 录像助手客户端。
 *
 * <p>录像文件躺在媒体节点自己的磁盘上，平台这边读不到。把一段时间的录像拼成一个可下载的文件
 * 要落到文件上，由部署在媒体节点旁边的录像助手完成，平台只提交任务、查进度。
 *
 * <p>助手对外只有三个接口，这里就只调这三个：
 *
 * <ul>
 *   <li>{@code api/record/info} —— 探活与节点录像信息
 *   <li>{@code /api/record/file/download/task/add} —— 提交下载任务，返回任务号
 *   <li>{@code /api/record/file/download/task/list} —— 查任务进度
 * </ul>
 *
 * <p>合并与打包是**长任务**，助手收下之后异步做，所以提交只拿得到任务号，拿不到下载地址；
 * 地址要等任务结束后从任务列表里取。节点没配助手端口时直接报"该节点未部署录像助手"，
 * 不做半截活、也不假装成功。
 */
@Component
public class VideoRecordAssistClient {

    private final RestTemplate http;

    public VideoRecordAssistClient(VideoRuntimeProperties properties) {
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(properties.getHttpTimeoutSeconds()));
        // 提交任务时助手要先检索文件，读超时给得比普通调用宽。
        factory.setReadTimeout(Duration.ofSeconds(properties.getHttpTimeoutSeconds() * 12L));
        http = new RestTemplate(factory);
    }

    /**
     * 提交一个录像下载任务：助手把这批文件拼成一个可下载的文件。
     *
     * @param files 文件的绝对路径，顺序即拼接顺序
     * @param callId 业务侧的关联号，之后按它查这次任务
     * @return 助手给出的任务号；任务是异步做的，这里拿不到下载地址
     */
    public String addDownloadTask(
            VideoMediaServerDO node,
            String app,
            String stream,
            String startTime,
            String endTime,
            String callId,
            List<String> files) {
        if (files == null || files.isEmpty()) throw exception(INVALID_ARGUMENT);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("app", app);
        payload.put("stream", stream);
        payload.put("startTime", startTime);
        payload.put("endTime", endTime);
        payload.put("callId", callId);
        payload.put("filePathList", files);
        Map<?, ?> body = post(node, "/api/record/file/download/task/add", payload);
        Object data = body.get("data");
        if (!(data instanceof String taskId) || taskId.isBlank()) throw exception(VIDEO_MEDIA_FAILED);
        return taskId;
    }

    /**
     * 查录像下载任务。
     *
     * <p>条件都可留空；{@code ended} 为真只看已完成的。完成的任务里带下载地址。
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> downloadTasks(
            VideoMediaServerDO node, String app, String stream, String callId, String taskId, Boolean ended) {
        Map<String, Object> args = new LinkedHashMap<>();
        if (app != null && !app.isBlank()) args.put("app", app);
        if (stream != null && !stream.isBlank()) args.put("stream", stream);
        if (callId != null && !callId.isBlank()) args.put("callId", callId);
        if (taskId != null && !taskId.isBlank()) args.put("taskId", taskId);
        if (ended != null) args.put("isEnd", ended);
        Map<?, ?> body = get(node, "/api/record/file/download/task/list", args);
        Object data = body.get("data");
        return data instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    /** 节点录像信息，兼作助手探活。 */
    public Map<?, ?> info(VideoMediaServerDO node) {
        return get(node, "/api/record/info", Map.of());
    }

    /** 节点是否部署了录像助手。 */
    public boolean available(VideoMediaServerDO node) {
        return node != null && node.getRecordAssistPort() != null && node.getRecordAssistPort() > 0;
    }

    private Map<?, ?> get(VideoMediaServerDO node, String path, Map<String, Object> args) {
        var builder = UriComponentsBuilder.fromUriString(base(node, path));
        args.forEach((key, value) -> builder.queryParam(key, String.valueOf(value)));
        return send(() -> http.getForObject(builder.build().toUriString(), Map.class));
    }

    private Map<?, ?> post(VideoMediaServerDO node, String path, Map<String, Object> payload) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return send(() -> http.postForObject(
                base(node, path), new HttpEntity<>(payload, headers), Map.class));
    }

    /** 助手地址；节点没配助手端口或主机名不合法时不发请求。 */
    private String base(VideoMediaServerDO node, String path) {
        if (!available(node)) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        String host = node.getApiHost();
        if (host == null || !host.matches("[A-Za-z0-9.:_-]{1,255}")) throw exception(INVALID_ARGUMENT);
        return UriComponentsBuilder.newInstance()
                .scheme("http")
                .host(host)
                .port(node.getRecordAssistPort())
                .path(path)
                .build()
                .toUriString();
    }

    private Map<?, ?> send(java.util.function.Supplier<Map<?, ?>> call) {
        try {
            Map<?, ?> body = call.get();
            if (body == null || !(body.get("code") instanceof Number code) || code.intValue() != 0)
                throw exception(VIDEO_MEDIA_FAILED);
            return body;
        } catch (org.springframework.web.client.RestClientException | IllegalArgumentException ex) {
            throw exception(VIDEO_MEDIA_FAILED);
        }
    }
}
