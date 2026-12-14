package com.mlr.module.iot.service.video.runtime;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;

import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** ZLMediaKit官方REST接口适配，凭据仅在请求体中，不写日志或返回到浏览器。 */
@Component
public class VideoZlmClient {
    private static final int MAX_SNAPSHOT_BYTES = 4 * 1024 * 1024;
    private final RestTemplate http;
    private final VideoRuntimeProperties properties;

    public VideoZlmClient(VideoRuntimeProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory =
                new SimpleClientHttpRequestFactory() {
                    @Override
                    protected void prepareConnection(
                            java.net.HttpURLConnection connection, String method)
                            throws java.io.IOException {
                        super.prepareConnection(connection, method);
                        connection.setInstanceFollowRedirects(false);
                    }
                };
        factory.setConnectTimeout(java.time.Duration.ofSeconds(properties.getHttpTimeoutSeconds()));
        factory.setReadTimeout(java.time.Duration.ofSeconds(properties.getHttpTimeoutSeconds()));
        http = new RestTemplate(factory);
    }

    /**
     * Hub 依赖的媒体回调；缺一个都会造成状态不准或资源不回收。
     *
     * <p>{@code on_publish} 尤其不能缺：缺了它媒体节点会接受任何人推上来的流，平台既不知情也拦不住。
     */
    public static final java.util.List<String> REQUIRED_HOOKS =
            java.util.List.of(
                    "on_play",
                    "on_publish",
                    "on_stream_changed",
                    "on_stream_none_reader",
                    "on_stream_not_found",
                    "on_rtp_server_timeout",
                    "on_send_rtp_stopped",
                    "on_record_mp4",
                    "on_server_keepalive",
                    "on_server_started");

    /** 文件鉴权仅在节点显式配置且核验通过后使用，不进入普通预览自动登记。 */
    public static final java.util.Set<String> EXPLICIT_HOOKS = java.util.Set.of("on_http_access");

    /**
     * 确认媒体节点的回调配置。
     *
     * <p>节点未开启自动配置时只做校验，不替运维改远端节点：缺少任一必需回调就拒绝开始播放，
     * 避免出现“能拉起流但无人观看不回收、节点掉线不知道”的半可用状态。
     * 开启自动配置的节点由 Hub 写入回调地址与心跳间隔，写入后重新读取确认生效。
     */
    public void verifyHooks(VideoMediaServerDO node) {
        String base = properties.getHookBaseUrl();
        if (base == null || properties.getHookSecret() == null)
            throw exception(VIDEO_RUNTIME_DISABLED);
        java.net.URI uri = java.net.URI.create(base);
        if (!java.util.Set.of("http", "https").contains(uri.getScheme())
                || uri.getHost() == null
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null) throw exception(INVALID_ARGUMENT);
        String path =
                base.replaceAll("/+$", "") + "/rpc-api/iot/video/hook/" + node.getId() + "/";
        String query =
                "?hookKey="
                        + java.net.URLEncoder.encode(
                                properties.getHookSecret(),
                                java.nio.charset.StandardCharsets.UTF_8);
        if (Boolean.TRUE.equals(node.getAutoConfig())) applyHookConfig(node, path, query);
        Map<?, ?> config = serverConfig(node);
        if (!"1".equals(String.valueOf(config.get("hook.enable"))))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        for (String hook : REQUIRED_HOOKS)
            if (!(path + hook + query).equals(config.get("hook." + hook)))
                throw exception(VIDEO_RUNTIME_UNAVAILABLE);
    }

    /** 只在访问录像文件时核验文件 Hook，不自动扩展普通预览的节点配置。 */
    public void verifyRecordFileHook(VideoMediaServerDO node) {
        String base = properties.getHookBaseUrl();
        String secret = properties.getHookSecret();
        if (base == null || secret == null || secret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 32)
            throw exception(VIDEO_RUNTIME_DISABLED);
        var uri = java.net.URI.create(base);
        if (!java.util.Set.of("http", "https").contains(uri.getScheme()) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null)
            throw exception(INVALID_ARGUMENT);
        String expected = base.replaceAll("/+$", "") + "/rpc-api/iot/video/hook/" + node.getId()
                + "/on_http_access?hookKey=" + java.net.URLEncoder.encode(secret, java.nio.charset.StandardCharsets.UTF_8);
        Map<?, ?> config = serverConfig(node);
        if (!"1".equals(String.valueOf(config.get("hook.enable")))
                || !expected.equals(config.get("hook.on_http_access"))) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
    }

    /** 读取媒体节点当前配置。 */
    /** 读取媒体节点配置；运维页与拉流代理的命令模板都要用。 */
    public Map<?, ?> serverConfig(VideoMediaServerDO node) {
        Map<?, ?> result = call(node, "getServerConfig", Map.of());
        Object data = result.get("data");
        if (!(data instanceof java.util.List<?> list)
                || list.isEmpty()
                || !(list.get(0) instanceof Map<?, ?> config)) throw exception(VIDEO_MEDIA_FAILED);
        return config;
    }

    /** 向开启自动配置的节点写入回调地址与心跳间隔。 */
    private void applyHookConfig(VideoMediaServerDO node, String path, String query) {
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("hook.enable", 1);
        for (String hook : REQUIRED_HOOKS) args.put("hook." + hook, path + hook + query);
        if (node.getHookAliveInterval() != null && node.getHookAliveInterval() > 0)
            args.put("hook.alive_interval", node.getHookAliveInterval());
        call(node, "setServerConfig", args);
    }

    public int open(VideoMediaServerDO node, String stream, String ssrc, String mode) {
        if (!java.util.Set.of("UDP", "TCP-ACTIVE", "TCP-PASSIVE").contains(mode))
            throw exception(INVALID_ARGUMENT);
        int tcpMode = "UDP".equals(mode) ? 0 : "TCP-ACTIVE".equals(mode) ? 2 : 1;
        Map<?, ?> response =
                call(
                        node,
                        "openRtpServer",
                        Map.of(
                                "app",
                                "rtp",
                                "stream_id",
                                stream,
                                "port",
                                0,
                                "tcp_mode",
                                tcpMode,
                                "ssrc",
                                ssrc));
        Object port = response.get("port");
        if (!(port instanceof Number number) || number.intValue() < 1 || number.intValue() > 65535)
            throw exception(VIDEO_MEDIA_FAILED);
        return number.intValue();
    }

    public void connect(VideoMediaServerDO node, String stream, String host, int port) {
        validateHost(host);
        call(
                node,
                "connectRtpServer",
                Map.of("app", "rtp", "stream_id", stream, "dst_url", host, "dst_port", port));
    }

    public void close(VideoMediaServerDO node, String stream) {
        call(node, "closeRtpServer", Map.of("app", "rtp", "stream_id", stream));
    }

    /**
     * 校正收流过滤使用的 SSRC。
     *
     * <p>设备可以在应答里用自己的 SSRC；若不校正，按平台下发值过滤会把设备真正推来的包全部丢弃。
     */
    public void updateSsrc(VideoMediaServerDO node, String stream, String ssrc) {
        if (ssrc == null || !ssrc.matches("[0-9]{1,10}")) throw exception(INVALID_ARGUMENT);
        call(node, "updateRtpServerSSRC", Map.of("stream_id", stream, "ssrc", ssrc));
    }

    /** 判断媒体节点上是否真的存在该流，复用已有会话前必须确认，避免把不存在的流当成可播。 */
    public boolean streamExists(VideoMediaServerDO node, String app, String stream) {
        try {
            Map<?, ?> response =
                    call(node, "getMediaList", Map.of("app", app, "stream", stream));
            Object data = response.get("data");
            return data instanceof java.util.List<?> list && !list.isEmpty();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /**
     * 开始录制 MP4。
     *
     * @param node 媒体节点
     * @param app 应用名
     * @param stream 流名
     * @param maxSeconds 单个文件最长秒数，0 表示用节点默认切片时长
     */
    public void startRecord(VideoMediaServerDO node, String app, String stream, int maxSeconds) {
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("vhost", "__defaultVhost__");
        args.put("type", 1);
        args.put("app", app);
        args.put("stream", stream);
        if (maxSeconds > 0) args.put("max_second", maxSeconds);
        if (!Boolean.TRUE.equals(call(node, "startRecord", args).get("result")))
            throw exception(VIDEO_MEDIA_FAILED);
    }

    /** 停止录制 MP4；未确认停止时必须成功查询到未录制，不能吞掉网络异常。 */
    public void stopRecord(VideoMediaServerDO node, String app, String stream) {
        var result = call(node, "stopRecord", Map.of("vhost", "__defaultVhost__", "type", 1, "app", app, "stream", stream));
        if (!Boolean.TRUE.equals(result.get("result")) && isRecording(node, app, stream))
            throw exception(VIDEO_MEDIA_FAILED);
    }

    /** 返回播放器可展示的轨道信息，保留协议、编码和分辨率等白名单字段。 */
    public java.util.List<Map<String, Object>> trackInformation(VideoMediaServerDO node, String app, String stream) {
        Object data = call(node, "getMediaList", Map.of("app", app, "stream", stream)).get("data");
        if (!(data instanceof java.util.List<?> mediaList)) return java.util.List.of();
        for (Object media : mediaList) {
            if (!(media instanceof Map<?, ?> entry) || !(entry.get("tracks") instanceof java.util.List<?> tracks)) continue;
            return tracks.stream().filter(Map.class::isInstance).map(raw -> {
                Map<?, ?> track = (Map<?, ?>) raw;
                Map<String, Object> row = new java.util.LinkedHashMap<>();
                for (String field : java.util.List.of("codec_type", "codec_id_name", "width", "height", "fps", "sample_rate", "channels")) {
                    Object value = track.get(field);
                    if (value instanceof String || value instanceof Number) row.put(field, value);
                }
                return row;
            }).toList();
        }
        return java.util.List.of();
    }

    /** 查询是否正在录制。 */
    public boolean isRecording(VideoMediaServerDO node, String app, String stream) {
        Map<?, ?> response = call(node, "isRecording", Map.of("vhost", "__defaultVhost__", "type", 1, "app", app, "stream", stream));
        if (!(response.get("status") instanceof Boolean status)) throw exception(VIDEO_MEDIA_FAILED);
        return status;
    }

    /** 只有成功查询到空媒体清单才证明来源不存在；查询失败不能冒充已经停止。 */
    public boolean recordingSourceAbsent(VideoMediaServerDO node, String app, String stream) {
        Object data = call(node, "getMediaList", Map.of("app", app, "stream", stream)).get("data");
        if (!(data instanceof java.util.List<?> list)) throw exception(VIDEO_MEDIA_FAILED);
        return list.isEmpty();
    }
    /** 仅节点成功返回空列表才认定来源消失，连接失败不能当成已停止。 */
    public boolean sourceAbsent(VideoMediaServerDO node, String app, String stream) {
        return sourceAbsent(node, app, stream, null);
    }

    boolean sourceAbsent(VideoMediaServerDO node, String app, String stream, String schema) {
        Map<String, Object> filter = schema == null
                ? Map.of("app", app, "stream", stream)
                : Map.of("app", app, "stream", stream, "schema", schema);
        var result = call(node, "getMediaList", filter);
        // ZLM在空结果时返回code=0且省略data；call已拒绝非0码、HTTP及解析失败。
        if (!result.containsKey("data")) return true;
        Object data = result.get("data");
        if (!(data instanceof java.util.List<?> list)) throw exception(VIDEO_MEDIA_FAILED);
        return list.isEmpty();
    }

    /**
     * 把磁盘上的录像文件加载成一路可播的流。
     *
     * <p>用于云录像回放：文件在媒体节点本地，平台不下载文件，由节点直接点播成流。
     */
    public void loadRecordFile(VideoMediaServerDO node, String app, String stream, String filePath) {
        if (filePath == null || filePath.isBlank()) throw exception(INVALID_ARGUMENT);
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("vhost", "__defaultVhost__");
        args.put("app", app);
        args.put("stream", stream);
        args.put("file_path", filePath);
        args.put("file_repeat", 0);
        call(node, "loadMP4File", args);
    }

    /** 云录像回放拖动：stamp 是相对文件起点的毫秒数。 */
    public void seekRecord(VideoMediaServerDO node, String app, String stream, long stamp) {
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("vhost", "__defaultVhost__");
        args.put("app", app);
        args.put("stream", stream);
        args.put("stamp", Math.max(0, stamp));
        call(node, "seekRecordStamp", args);
    }

    /** 云录像回放倍速。 */
    public void recordSpeed(VideoMediaServerDO node, String app, String stream, double speed) {
        if (speed <= 0 || speed > 16) throw exception(INVALID_ARGUMENT);
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("vhost", "__defaultVhost__");
        args.put("app", app);
        args.put("stream", stream);
        args.put("speed", speed);
        call(node, "setRecordSpeed", args);
    }

    /**
     * 删除录像文件目录或单个文件。
     *
     * @param period 日期目录，形如 2026-09-20
     * @param name 文件名，为空表示删除整天目录
     */
    public void deleteRecord(
            VideoMediaServerDO node, String app, String stream, String period, String name) {
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("type", 1);
        args.put("app", app);
        args.put("stream", stream);
        if (period != null && !period.isBlank()) args.put("period", period);
        if (name != null && !name.isBlank()) args.put("name", name);
        call(node, "deleteRecordDirectory", args);
    }

    /**
     * 向对端发送 RTP 流（国标级联推流）。
     *
     * @param node 媒体节点
     * @param app 本地流所在应用名：国标流在 rtp，推流与拉流代理各自带应用名
     * @param stream 本地流名
     * @param ssrc 对端要求的 SSRC
     * @param host 对端接收地址
     * @param port 对端接收端口
     * @param udp true 为 UDP 发送，false 为 TCP 主动连接
     * @return 媒体节点实际使用的本地发送端口，写入应答 SDP
     */
    public int startSendRtp(
            VideoMediaServerDO node,
            String app,
            String stream,
            String ssrc,
            String host,
            int port,
            boolean udp) {
        return startSendRtp(node, app, stream, ssrc, host, port, udp, null);
    }

    /** 已在 SDP 中协商的发送端口必须原样绑定。 */
    public int startSendRtp(VideoMediaServerDO node, String app, String stream, String ssrc,
            String host, int port, boolean udp, Integer sourcePort) {
        validateHost(host);
        if (ssrc == null || !ssrc.matches("[0-9]{1,10}") || port < 1 || port > 65535)
            throw exception(INVALID_ARGUMENT);
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("vhost", "__defaultVhost__");
        args.put("app", app);
        args.put("stream", stream);
        args.put("ssrc", ssrc);
        args.put("dst_url", host);
        args.put("dst_port", port);
        args.put("is_udp", udp ? 1 : 0);
        // 按预留端口发出的音频与 ACK 分支 SDP 一致，使用裸 PCMA/PT=8。
        args.put("use_ps", sourcePort == null ? 1 : 0);
        args.put("pt", sourcePort == null ? 96 : 8);
        if (sourcePort != null) {
            args.put("only_audio", 1);
            if (sourcePort < 1 || sourcePort > 65535) throw exception(INVALID_ARGUMENT);
            args.put("src_port", sourcePort);
        }
        Map<?, ?> response = call(node, "startSendRtp", args);
        Object local = response.get("local_port");
        return local instanceof Number number ? number.intValue() : 0;
    }

    /** 原生TALK SDP只协商PCMA/8000、PT=8；不能把PS/PT=96的视频发送参数用于手机麦克风。 */
    public void startMicrophoneRtp(VideoMediaServerDO node, String app, String stream, String ssrc, String host, int port, boolean udp) {
        startMicrophoneRtp(node, app, stream, ssrc, host, port, udp, null);
    }
    public void startMicrophoneRtp(VideoMediaServerDO node, String app, String stream, String ssrc, String host, int port, boolean udp, Integer sourcePort) {
        validateHost(host);
        if (ssrc == null || !ssrc.matches("[0-9]{1,10}") || port < 1 || port > 65535) throw exception(INVALID_ARGUMENT);
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("vhost", "__defaultVhost__"); args.put("app", app); args.put("stream", stream); args.put("ssrc", ssrc);
        args.put("dst_url", host); args.put("dst_port", port); args.put("is_udp", udp ? 1 : 0);
        args.put("use_ps", 0); args.put("only_audio", 1); args.put("pt", 8);
        if (sourcePort != null) {
            if (sourcePort < 1 || sourcePort > 65535) throw exception(INVALID_ARGUMENT);
            args.put("src_port", sourcePort);
        }
        call(node, "startSendRtp", args);
    }

    /** 停止向对端发送 RTP 流。 */
    public void stopSendRtp(VideoMediaServerDO node, String app, String stream, String ssrc) {
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("vhost", "__defaultVhost__");
        args.put("app", app);
        args.put("stream", stream);
        if (ssrc != null && !ssrc.isBlank()) args.put("ssrc", ssrc);
        call(node, "stopSendRtp", args);
    }

    /**
     * 让媒体节点去拉流源取流。
     *
     * <p>按需拉流的代理由无人观看回调关闭，常驻代理则由本方法与节点巡检维持。
     *
     * @param rtpType rtsp 拉流传输方式，0 为 TCP、1 为 UDP，其他源忽略
     */
    public void addStreamProxy(
            VideoMediaServerDO node,
            String app,
            String stream,
            String url,
            int rtpType,
            int timeoutMs,
            boolean audio,
            boolean mp4) {
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("vhost", "__defaultVhost__");
        args.put("app", app);
        args.put("stream", stream);
        args.put("url", url);
        args.put("retry_count", -1);
        args.put("rtp_type", rtpType);
        args.put("timeout_sec", Math.max(1, timeoutMs / 1000));
        args.put("enable_audio", audio ? 1 : 0);
        args.put("enable_mp4", mp4 ? 1 : 0);
        call(node, "addStreamProxy", args);
    }

    /**
     * 让媒体节点用 ffmpeg 拉流。
     *
     * <p>用于内置拉流拿不下来的源（需要转码或特殊协议）；目标地址固定推回本节点的 rtmp 端口，
     * 转码命令模板由媒体节点侧配置，Hub 只传模板键，不下发命令行。
     */
    public void addFfmpegSource(
            VideoMediaServerDO node,
            String app,
            String stream,
            String srcUrl,
            String cmdKey,
            int timeoutMs,
            boolean mp4) {
        if (node.getRtmpPort() == null) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("src_url", srcUrl);
        args.put(
                "dst_url",
                "rtmp://127.0.0.1:" + node.getRtmpPort() + "/" + app + "/" + stream);
        args.put("timeout_ms", timeoutMs);
        args.put("enable_hls", 0);
        args.put("enable_mp4", mp4 ? 1 : 0);
        if (cmdKey != null && !cmdKey.isBlank()) args.put("ffmpeg_cmd_key", cmdKey);
        call(node, "addFFmpegSource", args);
    }

    /** 创建本节点内部转码；推流令牌由运行时提供，仅在请求体传递。 */
    public String addTranscodeSource(VideoMediaServerDO node, String srcUrl, String dstUrl) {
        validateTranscodeUrl(srcUrl, "rtsp", node.getRtspPort(), true);
        validateTranscodeUrl(dstUrl, "rtmp", node.getRtmpPort(), true);
        Map<?, ?> response = call(node, "addFFmpegSource", Map.of(
                "src_url", srcUrl, "dst_url", dstUrl, "timeout_ms", 10000,
                "enable_hls", 0, "enable_mp4", 0));
        if (!(response.get("data") instanceof Map<?, ?> data)) throw exception(VIDEO_MEDIA_FAILED);
        return transcodeKey(data);
    }

    /** 按持久化目标地址恢复真实任务键；不推算任务键，也不向调用方暴露列表。 */
    public String findTranscodeKey(VideoMediaServerDO node, String dstUrl) {
        validateTranscodeUrl(dstUrl, "rtmp", node.getRtmpPort(), true);
        String found = null;
        for (Map<?, ?> item : transcodeSources(node)) {
            if (!dstUrl.equals(item.get("dst_url"))) continue;
            if (found != null) throw exception(VIDEO_MEDIA_FAILED);
            found = transcodeKey(item);
        }
        return found;
    }

    /** 未确认删除时必须重新查询并确认任务已不存在，查询失败保持失败关闭。 */
    public void deleteTranscodeSource(VideoMediaServerDO node, String key) {
        if (key == null || key.isBlank()) throw exception(INVALID_ARGUMENT);
        try {
            Map<?, ?> response = call(node, "delFFmpegSource", Map.of("key", key));
            if (response.get("data") instanceof Map<?, ?> data
                    && Boolean.TRUE.equals(data.get("flag"))) return;
        } catch (com.mlr.framework.common.exception.ServiceException ex) {
            // 接口未确认结果时，用当前节点任务列表确认是否已经完成删除。
        }
        Map<?, ?> sources = call(node, "listFFmpegSource", Map.of());
        // 现网节点在任务全部退出时返回仅含成功码的对象，可据此确认已知任务不存在。
        if (sources.size() == 1 && sources.containsKey("code")) return;
        for (Map<?, ?> item : validateTranscodeSources(sources.get("data"))) {
            if (key.equals(transcodeKey(item))) throw exception(VIDEO_MEDIA_FAILED);
        }
    }

    private java.util.List<Map<?, ?>> transcodeSources(VideoMediaServerDO node) {
        return validateTranscodeSources(call(node, "listFFmpegSource", Map.of()).get("data"));
    }

    private java.util.List<Map<?, ?>> validateTranscodeSources(Object data) {
        if (!(data instanceof java.util.List<?> list)) throw exception(VIDEO_MEDIA_FAILED);
        java.util.List<Map<?, ?>> result = new java.util.ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> entry)
                    || !(entry.get("dst_url") instanceof String destination) || destination.isBlank())
                throw exception(VIDEO_MEDIA_FAILED);
            transcodeKey(entry);
            result.add(entry);
        }
        return result;
    }

    private String transcodeKey(Map<?, ?> data) {
        if (!(data.get("key") instanceof String key) || key.isBlank()) throw exception(VIDEO_MEDIA_FAILED);
        return key;
    }

    private void validateTranscodeUrl(String value, String scheme, Integer port, boolean publish) {
        if (value == null || port == null || port < 1 || port > 65535) throw exception(INVALID_ARGUMENT);
        try {
            java.net.URI uri = java.net.URI.create(value);
            if (!scheme.equals(uri.getScheme()) || !"127.0.0.1".equals(uri.getHost())
                    || uri.getPort() != port || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                    || uri.getRawPath() == null || !uri.getRawPath().matches("/rtp/[A-Za-z0-9_-]{1,255}"))
                throw exception(INVALID_ARGUMENT);
            String query = uri.getRawQuery();
            if (query != null && !query.matches("token=[A-Za-z0-9_.~%+-]+")) throw exception(INVALID_ARGUMENT);
            if (publish && query == null) throw exception(INVALID_ARGUMENT);
        } catch (IllegalArgumentException ex) {
            throw exception(INVALID_ARGUMENT);
        }
    }

    /**
     * 对正在播的流截一张图。
     *
     * <p>媒体节点直接返回 JPEG 字节；截不到（流不在、超时）就抛出媒体失败，不返回一张空图糊弄调用方。
     *
     * @param timeoutSeconds 等待截图的秒数，流刚起来时需要等关键帧
     * @param token 会话播放令牌：节点内部 ffmpeg 拉流同样经 on_play 鉴权，不带令牌会被拒
     */
    public byte[] snapshot(
            VideoMediaServerDO node, String app, String stream, int timeoutSeconds, String token) {
        validateHost(node.getApiHost());
        if (node.getSecret() == null || node.getSecret().isBlank())
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        try {
            // 截图由媒体节点容器内的ffmpeg执行；数据库rtspPort是客户端公开端口，不能当容器回环端口。
            Object configured = serverConfig(node).get("rtsp.port");
            int localPort = Integer.parseInt(String.valueOf(configured));
            if (localPort < 1 || localPort > 65535) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            String source =
                    UriComponentsBuilder.newInstance()
                            .scheme("rtsp")
                            .host("127.0.0.1")
                            .port(localPort)
                            .path("/" + app + "/" + stream)
                            .queryParamIfPresent("token", java.util.Optional.ofNullable(token))
                            .build()
                            .toUriString();
            return snapshotSource(node, source, timeoutSeconds);
        } catch (org.springframework.web.client.RestClientException | IllegalArgumentException ex) {
            throw exception(VIDEO_MEDIA_FAILED);
        }
    }

    /** 从已逐文件授权的同节点私网地址截取录像封面，临时图片在请求结束时删除。 */
    public byte[] recordCover(VideoMediaServerDO node, java.net.URI file) {
        if (!"http".equals(file.getScheme()) || !Objects.equals(node.getApiHost(), file.getHost())
                || !Objects.equals(node.getApiPort(), file.getPort()) || file.getRawUserInfo() != null
                || file.getRawFragment() != null) {
            throw exception(INVALID_ARGUMENT);
        }
        Path cover = null;
        Process extractor = null;
        try {
            cover = Files.createTempFile("mlr-record-cover-", ".jpg");
            // 媒体节点的直播抓图依赖 RTSP 参数。录像走 HTTP，仅使用原文件的可独立解码关键帧。
            extractor = new ProcessBuilder("ffmpeg", "-nostdin", "-v", "error",
                    "-protocol_whitelist", "http,tcp", "-rw_timeout", "5000000",
                    "-skip_frame", "nokey", "-err_detect", "explode", "-i", file.toASCIIString(),
                    "-map", "0:v:0", "-an", "-vf",
                    "scale=480:270:force_original_aspect_ratio=decrease:force_divisible_by=2",
                    "-frames:v", "1", "-c:v", "mjpeg", "-update", "1", "-y", cover.toString())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!extractor.waitFor(10, TimeUnit.SECONDS) || extractor.exitValue() != 0
                    || Files.size(cover) > MAX_SNAPSHOT_BYTES) {
                throw exception(VIDEO_MEDIA_FAILED);
            }
            byte[] jpeg = Files.readAllBytes(cover);
            if (!hasSnapshotPicture(jpeg)) {
                throw exception(VIDEO_MEDIA_FAILED);
            }
            return jpeg;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw exception(VIDEO_MEDIA_FAILED);
        } catch (IOException ex) {
            throw exception(VIDEO_MEDIA_FAILED);
        } finally {
            if (extractor != null && extractor.isAlive()) {
                extractor.destroyForcibly();
            }
            if (cover != null) {
                try {
                    Files.deleteIfExists(cover);
                } catch (IOException ignored) {
                    // 清理失败不覆盖当次结果，临时目录仍由服务运行环境回收。
                }
            }
        }
    }

    private byte[] snapshotSource(VideoMediaServerDO node, String source, int timeoutSeconds) {
        try {
            String uri =
                    UriComponentsBuilder.newInstance()
                            .scheme("http")
                            .host(node.getApiHost())
                            .port(node.getApiPort())
                            .path("/index/api/getSnap")
                            .queryParam("secret", node.getSecret())
                            .queryParam("url", source)
                            .queryParam("timeout_sec", Math.max(1, Math.min(30, timeoutSeconds)))
                            .queryParam("expire_sec", 1)
                            .build()
                            .toUriString();
            byte[] image = http.getForObject(uri, byte[].class);
            if (!hasSnapshotPicture(image)) {
                throw exception(VIDEO_MEDIA_FAILED);
            }
            return image;
        } catch (org.springframework.web.client.RestClientException | IllegalArgumentException ex) {
            throw exception(VIDEO_MEDIA_FAILED);
        }
    }

    /** 截图可能是 FFmpeg 用缺失的参考帧补出的纯色 JPEG，发布前抽样核对画面细节。 */
    private boolean hasSnapshotPicture(byte[] jpeg) {
        if (jpeg == null || jpeg.length < 128 || jpeg.length > MAX_SNAPSHOT_BYTES
                || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8
                || (jpeg[jpeg.length - 2] & 0xFF) != 0xFF || (jpeg[jpeg.length - 1] & 0xFF) != 0xD9) {
            return false;
        }
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(jpeg))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return false;
            }
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if ((long) width * height > 64_000_000) {
                    return false;
                }
                // 缩略抽样覆盖全画面，避免解出整张高分辨率图片后再判断纯色。
                var sampling = reader.getDefaultReadParam();
                sampling.setSourceSubsampling(Math.max(1, Math.ceilDiv(width, 64)),
                        Math.max(1, Math.ceilDiv(height, 36)), 0, 0);
                return hasLuminanceVariation(reader.read(0, sampling));
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException ex) {
            return false;
        }
    }

    private boolean hasLuminanceVariation(BufferedImage frame) {
        long sum = 0;
        long squares = 0;
        long pixels = (long) frame.getWidth() * frame.getHeight();
        for (int y = 0; y < frame.getHeight(); y++) {
            for (int x = 0; x < frame.getWidth(); x++) {
                int rgb = frame.getRGB(x, y);
                int luminance = ((rgb >>> 16 & 255) * 77 + (rgb >>> 8 & 255) * 150 + (rgb & 255) * 29) >>> 8;
                sum += luminance;
                squares += luminance * luminance;
            }
        }
        // 只过滤亮度标准差不超过 3 的近纯色帧，保留有细节的夜间与黑白画面。
        return pixels * squares - sum * sum > 9 * pixels * pixels;
    }

    /** 媒体节点上当前的全部流；读不到时抛出媒体失败，由调用方决定怎么显示。 */
    @SuppressWarnings("unchecked")
    public java.util.List<Map<String, Object>> mediaList(VideoMediaServerDO node) {
        Map<?, ?> response = call(node, "getMediaList", Map.of());
        Object data = response.get("data");
        return data instanceof java.util.List<?> list
                ? (java.util.List<Map<String, Object>>) list
                : java.util.List.of();
    }

    /**
     * 节点上当前开着的全部收流端口。
     *
     * <p>用来和平台的运行登记对账：节点上开着、平台却不认识的那些，就是没释放干净的端口。
     */
    @SuppressWarnings("unchecked")
    public java.util.List<Map<String, Object>> rtpServers(VideoMediaServerDO node) {
        Map<?, ?> response = call(node, "listRtpServer", Map.of());
        Object data = response.get("data");
        return data instanceof java.util.List<?> list
                ? (java.util.List<Map<String, Object>>) list
                : java.util.List.of();
    }

    /**
     * 暂停这一路收流的 SSRC 校验。
     *
     * <p>有些设备回的 SSRC 与信令里协商的对不上，流到了却被节点按不匹配丢掉。
     * 暂停校验能让流先通，代价是这个端口会收下任何发到它的流。
     */
    public void pauseRtpCheck(VideoMediaServerDO node, String stream) {
        call(node, "pauseRtpCheck", Map.of("stream_id", stream));
    }

    /** 恢复这一路收流的 SSRC 校验。 */
    public void resumeRtpCheck(VideoMediaServerDO node, String stream) {
        call(node, "resumeRtpCheck", Map.of("stream_id", stream));
    }

    /** 关闭媒体节点上的流（不经 RTP 服务），用于停止推流与代理产生的流。 */
    public void closeStream(VideoMediaServerDO node, String app, String stream) {
        call(
                node,
                "close_streams",
                Map.of("app", app, "stream", stream, "force", 1, "schema", "rtsp"));
    }

    static void validateHost(String host) {
        if (host == null
                || host.length() > 253
                || !host.matches("[A-Za-z0-9.-]+")
                || host.startsWith(".")
                || host.endsWith(".")) throw exception(INVALID_ARGUMENT);
    }

    private Map<?, ?> call(VideoMediaServerDO node, String method, Map<String, Object> args) {
        if (node.getSecret() == null || node.getSecret().isBlank())
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        validateHost(node.getApiHost());
        try {
            String uri =
                    UriComponentsBuilder.newInstance()
                            .scheme("http")
                            .host(node.getApiHost())
                            .port(node.getApiPort())
                            .path("/index/api/" + method)
                            .build()
                            .toUriString();
            LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            args.forEach((key, value) -> form.add(key, String.valueOf(value)));
            form.add("secret", node.getSecret());
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
            Map<?, ?> body = http.postForObject(uri, new HttpEntity<>(form, headers), Map.class);
            if (body == null || !(body.get("code") instanceof Number code) || code.intValue() != 0)
                throw exception(VIDEO_MEDIA_FAILED);
            return body;
        } catch (org.springframework.web.client.RestClientException | IllegalArgumentException ex) {
            throw exception(VIDEO_MEDIA_FAILED);
        }
    }

    /** SDP只转交已登记节点；APP不接收媒体节点密钥、推流密钥或可指定的目标地址。 */
    public String publishMicrophone(VideoMediaServerDO node, String stream, String token, String sdp) {
        return negotiateAudio(node, VideoMobileTalkService.MICROPHONE_APP, stream, token, sdp, "push");
    }

    public String negotiateAudio(VideoMediaServerDO node, String app, String stream, String token, String sdp, String type) {
        validateHost(node.getApiHost());
        try {
            String uri = UriComponentsBuilder.newInstance().scheme("http").host(node.getApiHost())
                    .port(node.getApiPort()).path("/index/api/webrtc")
                    .queryParam("app", app).queryParam("stream", stream)
                    .queryParam("type", type).queryParam("token", token).build().toUriString();
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.TEXT_PLAIN);
            Map<?, ?> result = http.postForObject(uri, new HttpEntity<>(sdp, headers), Map.class);
            if (result == null || !(result.get("code") instanceof Number code) || code.intValue() != 0
                    || !(result.get("sdp") instanceof String answer) || answer.length() > 65536)
                throw exception(VIDEO_MEDIA_FAILED);
            return answer;
        } catch (org.springframework.web.client.RestClientException | IllegalArgumentException e) {
            throw exception(VIDEO_MEDIA_FAILED);
        }
    }
}
