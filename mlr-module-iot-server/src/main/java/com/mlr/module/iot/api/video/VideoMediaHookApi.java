package com.mlr.module.iot.api.video;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.tenant.core.aop.TenantIgnore;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.source.VideoStreamSourceService;

import jakarta.annotation.security.PermitAll;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * ZLMediaKit 回调入口。
 *
 * <p>响应沿用媒体服务的原生协议：code 为 0 表示接受。鉴权失败一律返回非零，且不改变任何会话状态，
 * 未鉴权的回调不能用来把会话推进到就绪或停止。
 */
@RestController
@Slf4j
@RequiredArgsConstructor
@TenantIgnore
@RequestMapping("/rpc-api/iot/video/hook/{nodeId}")
public class VideoMediaHookApi {

    private static final Map<String, Object> OK = Map.of("code", 0, "msg", ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_OK_MESSAGE);

    /** 国标收流固定使用的媒体应用名；其余应用名一律按推流、拉流代理处理。 */
    private static final String GB_APP = VideoStreamSourceService.GB_APP;

    private final VideoRuntimeService service;
    @jakarta.annotation.Resource private com.mlr.module.iot.service.video.record.VideoRecordFileAccessService fileAccess;
    private final VideoStreamSourceService sources;
    private final com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService platforms;

    /** 流注册与注销：到流才算媒体就绪，离流按中断处理。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_stream_changed")
    public ResponseEntity<Map<String, Object>> stream(
            @PathVariable Long nodeId,
            @RequestParam String hookKey,
            @RequestBody Map<String, Object> body) {
        try {
            // 同一路流各协议各回调一次，统一只认 rtsp 那次，避免同一事件被处理多遍；
            // 但密钥要先验，不给未认证的调用方一个成功应答。
            service.verifyHookNode(hookKey, nodeId, text(body, "mediaServerId"));
            if (!"rtsp".equals(text(body, "schema"))) return ResponseEntity.ok(OK);
            if (!GB_APP.equals(text(body, "app"))) {
                sources.streamChanged(
                        hookKey,
                        nodeId,
                        text(body, "mediaServerId"),
                        text(body, "app"),
                        text(body, "stream"),
                        Boolean.TRUE.equals(body.get("regist")));
                return ResponseEntity.ok(OK);
            }
            boolean registered = Boolean.TRUE.equals(body.get("regist"));
            // 平台主动停止时先关收流端口、释放流名，节点随后才发离流回调：会话已收尾，按幂等回成功
            if (!registered && !service.hasStreamOwner(text(body, "stream"))) return ResponseEntity.ok(OK);
            service.validateHook(
                    hookKey,
                    nodeId,
                    text(body, "app"),
                    text(body, "stream"),
                    text(body, "mediaServerId"));
            service.mediaHook(hookKey, nodeId, text(body, "app"), text(body, "stream"), registered);
            return ResponseEntity.ok(OK);
        } catch (RuntimeException ex) {
            log.warn("[stream][节点{}流{}回调被拒：{}]", nodeId, text(body, "stream"), ex.getMessage());
            // ZLM 会重试 HTTP 失败，HTTP 200 携带非零业务码只表示拒绝。
            HttpStatus status = ex instanceof VideoRuntimeService.MediaSourceProbeUnavailableException
                    ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.OK;
            return ResponseEntity.status(status)
                    .body(Map.of("code", -1, "msg", ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_STREAM_MESSAGE));
        }
    }

    /** 播放鉴权：凭据必须与流、租户和会话匹配，过期即拒绝。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_play")
    public Map<String, Object> play(
            @PathVariable Long nodeId,
            @RequestParam String hookKey,
            @RequestBody Map<String, Object> body) {
        try {
            if (!GB_APP.equals(text(body, "app"))) {
                sources.authorizePlay(
                        hookKey,
                        nodeId,
                        text(body, "app"),
                        text(body, "stream"),
                        param(text(body, "params"), "token"));
                return OK;
            }
            service.validateHook(
                    hookKey,
                    nodeId,
                    text(body, "app"),
                    text(body, "stream"),
                    text(body, "mediaServerId"));
            service.authorizePlay(
                    hookKey,
                    nodeId,
                    text(body, "app"),
                    text(body, "stream"),
                    param(text(body, "params"), "token"));
            return OK;
        } catch (RuntimeException ex) {
            log.warn("[play][节点{}拒绝播放 {}/{} 来源{}：{}]", nodeId, text(body, "app"), text(body, "stream"), text(body, "ip"), ex.getMessage());
            return Map.of("code", -1, "msg", ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_PLAY_MESSAGE);
        }
    }

    /** 文件访问与流播放分别鉴权；second=0 禁止目录 Cookie 放行其他文件。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_http_access")
    public Map<String, Object> file(
            @PathVariable Long nodeId, @RequestParam String hookKey, @RequestBody Map<String, Object> body) {
        try {
            String nodeCode = text(body, "mediaServerId");
            if (nodeCode == null || nodeCode.isBlank()) throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_FILE_MESSAGE);
            service.verifyHookNode(hookKey, nodeId, nodeCode);
            String params = text(body, "params");
            if (params == null || params.length() > 8192) throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_FILE_MESSAGE_2);
            String token = null;
            for (String pair : params.split("&")) {
                if (!pair.startsWith("token=")) continue;
                if (token != null) throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_FILE_MESSAGE_3);
                token = URLDecoder.decode(pair.substring(6), StandardCharsets.UTF_8);
            }
            if (!(body.get("is_dir") instanceof Boolean directory)) throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_FILE_MESSAGE_4);
            fileAccess.authorize(nodeId, text(body, "path"), text(body, "file_path"), directory, token);
            return Map.of("code", 0, "err", "", "path", "", "second", 0);
        } catch (RuntimeException ex) {
            // 文件 Hook 的 code 固定为0，非空 err 才表示拒绝；不返回异常或记录凭据。
            return Map.of("code", 0, "err", "录像文件授权无效或已过期", "path", "", "second", 0);
        }
    }

    /** 无人观看：返回 close=true 表示媒体节点可以关闭该流。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_stream_none_reader")
    public Map<String, Object> noneReader(
            @PathVariable Long nodeId,
            @RequestParam String hookKey,
            @RequestBody Map<String, Object> body) {
        try {
            boolean close =
                    GB_APP.equals(text(body, "app"))
                            ? service.noneReaderHook(
                                    hookKey, nodeId, text(body, "app"), text(body, "stream"))
                            : sources.noneReader(
                                    hookKey, nodeId, text(body, "app"), text(body, "stream"));
            return Map.of("code", 0, "close", close);
        } catch (RuntimeException ex) {
            return Map.of("code", 0, "close", false);
        }
    }

    /**
     * 发流停止。
     *
     * <p>平台往上级、往设备或往第三方发的流停掉时，对端不会给平台任何信令，只有这条回调会到。
     * 不处理的话登记会一直停在「正在发送」，页面显示在推流而对端什么都收不到。
     */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_send_rtp_stopped")
    public Map<String, Object> sendRtpStopped(
            @PathVariable Long nodeId,
            @RequestParam String hookKey,
            @RequestBody Map<String, Object> body) {
        try {
            service.verifyHookNode(hookKey, nodeId, text(body, "mediaServerId"));
            String app = text(body, "app");
            String stream = text(body, "stream");
            service.sendRtpStoppedHook(hookKey, nodeId, app, stream);
            platforms.sendRtpStopped(nodeId, app, stream);
            return OK;
        } catch (RuntimeException ex) {
            return Map.of("code", -1, "msg", ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_STREAM_MESSAGE);
        }
    }

    /** 收流端口超时：设备迟迟没有推流，释放会话与端口。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_rtp_server_timeout")
    public Map<String, Object> rtpTimeout(
            @PathVariable Long nodeId,
            @RequestParam String hookKey,
            @RequestBody Map<String, Object> body) {
        try {
            service.rtpTimeoutHook(hookKey, nodeId, text(body, "stream_id"));
            return OK;
        } catch (RuntimeException ex) {
            return Map.of("code", -1, "msg", ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_STREAM_MESSAGE);
        }
    }

    /**
     * 推流鉴权。
     *
     * <p>只接受已登记的推流来源；登记了密钥的必须带上匹配的签名，未登记或签名不符一律拒绝，
     * 不让任意推流端在平台上凭空出现一路流。
     */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_publish")
    public Map<String, Object> publish(
            @PathVariable Long nodeId,
            @RequestParam String hookKey,
            @RequestBody Map<String, Object> body) {
        try {
            return sources.publishAuth(
                    hookKey,
                    nodeId,
                    text(body, "mediaServerId"),
                    text(body, "app"),
                    text(body, "stream"),
                    text(body, "params"));
        } catch (RuntimeException ex) {
            log.warn("[publish][节点{}拒绝推流 {}/{}：{}]", nodeId, text(body, "app"), text(body, "stream"), ex.getMessage());
            return Map.of("code", -1, "msg", ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_PUBLISH_MESSAGE);
        }
    }

    /**
     * 流不存在。
     *
     * <p>按需拉流的代理在这里被拉起；国标流不在此处触发，设备取流一律由平台侧发起。
     */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_stream_not_found")
    public Map<String, Object> notFound(
            @PathVariable Long nodeId,
            @RequestParam String hookKey,
            @RequestBody Map<String, Object> body) {
        try {
            sources.pullOnDemand(
                    hookKey,
                    nodeId,
                    text(body, "mediaServerId"),
                    text(body, "app"),
                    text(body, "stream"));
            return OK;
        } catch (RuntimeException ex) {
            return Map.of("code", -1, "msg", ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_NOT_FOUND_MESSAGE);
        }
    }

    /** 录像文件写完：把文件落成云录像索引，租户由流所属通道决定。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_record_mp4")
    public Map<String, Object> recordMp4(
            @PathVariable Long nodeId,
            @RequestParam String hookKey,
            @RequestBody Map<String, Object> body) {
        try {
            service.recordFinished(hookKey, nodeId, text(body, "mediaServerId"), body);
            return OK;
        } catch (RuntimeException ex) {
            return Map.of("code", -1, "msg", ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_RECORD_MP4_MESSAGE);
        }
    }

    /** 媒体节点心跳：刷新节点在线状态，掉线后会话不再被当成可播。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_server_keepalive")
    public Map<String, Object> keepalive(
            @PathVariable Long nodeId,
            @RequestParam String hookKey,
            @RequestBody Map<String, Object> body) {
        try {
            service.nodeKeepalive(hookKey, text(body, "mediaServerId"));
            return OK;
        } catch (RuntimeException ex) {
            return Map.of("code", -1, "msg", ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_KEEPALIVE_MESSAGE);
        }
    }

    /** 媒体节点启动：与心跳同样处理，节点重启后立即恢复为在线。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    @PermitAll
    @PostMapping("/on_server_started")
    public Map<String, Object> started(
            @PathVariable Long nodeId,
            @RequestParam String hookKey,
            @RequestBody Map<String, Object> body) {
        try {
            service.nodeKeepalive(hookKey, text(body, "mediaServerId"));
            return OK;
        } catch (RuntimeException ex) {
            return Map.of("code", -1, "msg", ErrorCodeConstants.VIDEO_MEDIA_HOOK_API_KEEPALIVE_MESSAGE);
        }
    }

    private String text(Map<String, Object> value, String key) {
        Object v = value.get(key);
        return v instanceof String s ? s : null;
    }

    /** 从媒体服务转发的查询串中取参数值。 */
    private String param(String params, String name) {
        if (params == null) return null;
        for (String pair : params.split("&")) {
            String prefix = name + "=";
            if (pair.startsWith(prefix))
                return URLDecoder.decode(pair.substring(prefix.length()), StandardCharsets.UTF_8);
        }
        return null;
    }
}
