package com.mlr.module.iot.controller.admin.video.runtime;

import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.service.video.runtime.VideoMediaQueryService;
import com.mlr.module.iot.service.video.runtime.VideoThirdPartyRtpService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 媒体运行查询与第三方 RTP 收发。
 *
 * <p>前者是运维要看的"现在有哪些流、节点忙不忙"，后者给非国标的外部系统对接用。
 */
@Tag(name = "管理后台 - 视频媒体运行")
@RestController
@RequiredArgsConstructor
@RequestMapping("/iot/video/media")
public class VideoMediaController {

    private final VideoMediaQueryService queries;
    private final VideoThirdPartyRtpService third;

    @GetMapping("/sessions")
    @Operation(summary = "当前租户的媒体会话列表")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<List<Map<String, Object>>> sessions() {
        return success(queries.sessions());
    }

    @GetMapping("/active-streams")
    @Operation(summary = "媒体节点上的活动流")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:query')")
    public CommonResult<List<Map<String, Object>>> activeStreams(
            @RequestParam(required = false) Long mediaServerId) {
        return success(queries.activeStreams(mediaServerId));
    }

    @GetMapping("/load")
    @Operation(summary = "媒体节点负载")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:query')")
    public CommonResult<List<Map<String, Object>>> load() {
        return success(queries.load());
    }

    @GetMapping("/rtp-servers")
    @Operation(summary = "节点收流端口与平台登记的对账")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:query')")
    public CommonResult<List<Map<String, Object>>> rtpServers(@RequestParam Long mediaServerId) {
        return success(queries.rtpServers(mediaServerId));
    }

    @PostMapping("/rtp-check")
    @Operation(summary = "暂停或恢复收流的 SSRC 校验")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<Boolean> rtpCheck(
            @RequestParam String sessionId, @RequestParam boolean paused) {
        queries.rtpCheck(sessionId, paused);
        return success(true);
    }

    @GetMapping("/ffmpeg-templates")
    @Operation(summary = "媒体节点的 ffmpeg 命令模板")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-proxy:query')")
    public CommonResult<Map<String, String>> ffmpegTemplates(@RequestParam Long mediaServerId) {
        return success(queries.ffmpegTemplates(mediaServerId));
    }

    @PostMapping("/rtp/receive/open")
    @Operation(summary = "开一个第三方收流端口")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<Map<String, Object>> openReceive(
            @RequestParam(required = false) Long mediaServerId,
            @RequestParam(required = false) String ssrc,
            @RequestParam(required = false) String streamMode) {
        return success(third.openReceive(mediaServerId, ssrc, streamMode));
    }

    @PostMapping("/rtp/receive/close")
    @Operation(summary = "关闭第三方收流端口")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<Boolean> closeReceive(@RequestParam String id) {
        third.closeReceive(id);
        return success(true);
    }

    @PostMapping("/rtp/send/start")
    @Operation(summary = "把一路流发给第三方")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<Map<String, Object>> startSend(
            @RequestParam String sourceId,
            @RequestParam String host,
            @RequestParam Integer port,
            @RequestParam String ssrc,
            @RequestParam(required = false) Boolean udp) {
        return success(third.startSend(sourceId, host, port, ssrc, !Boolean.FALSE.equals(udp)));
    }

    @PostMapping("/rtp/send/stop")
    @Operation(summary = "停止发给第三方")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<Boolean> stopSend(@RequestParam String id) {
        third.stopSend(id);
        return success(true);
    }
}
