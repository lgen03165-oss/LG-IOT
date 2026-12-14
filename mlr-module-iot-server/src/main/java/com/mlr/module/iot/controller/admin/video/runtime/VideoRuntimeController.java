package com.mlr.module.iot.controller.admin.video.runtime;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.security.core.service.SecurityFrameworkService;
import com.mlr.module.iot.controller.admin.video.runtime.vo.*;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;

import io.swagger.v3.oas.annotations.Operation;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 视频信令操作入口，状态查询与停止使用操作所属业务权限。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/iot/video/runtime")
public class VideoRuntimeController {
    private final VideoRuntimeService service;
    private final com.mlr.module.iot.service.video.broadcast.VideoBroadcastService broadcasts;
    private final com.mlr.module.iot.service.video.broadcast.VideoTalkService talks;
    private final SecurityFrameworkService security;

    @PostMapping("/catalog")
    @PreAuthorize("@ss.hasPermission('iot:video-device:sync')")
    public CommonResult<VideoTaskRespVO> catalog(@RequestParam Long deviceId) {
        return success(service.catalog(deviceId));
    }

    @GetMapping("/catalog/status")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query')")
    public CommonResult<VideoTaskRespVO> catalogStatus(@RequestParam Long deviceId) {
        return success(service.catalogStatus(deviceId));
    }

    @GetMapping("/device-moments")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query')")
    public CommonResult<java.util.List<java.util.Map<String, Object>>> deviceMoments(
            @RequestParam Long deviceId,
            @RequestParam(defaultValue = "keepalive") String kind,
            @RequestParam(required = false) Integer count) {
        return success(service.deviceMoments(deviceId, kind, count));
    }

    /** 对当前设备读取不同类型的订阅回执。 */
    @GetMapping("/device-subscriptions")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query')")
    public CommonResult<java.util.Map<String, com.mlr.module.iot.service.video.runtime.VideoRuntimeStore.SubscriptionStatus>>
            deviceSubscriptions(@RequestParam Long deviceId) {
        return success(service.getSubscriptionStatuses(deviceId));
    }

    @PostMapping("/device-info")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query-device')")
    public CommonResult<VideoTaskRespVO> deviceInfo(@RequestParam Long deviceId) {
        return success(service.deviceInfo(deviceId));
    }

    @PostMapping("/device-status")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query-device')")
    public CommonResult<VideoTaskRespVO> deviceStatus(@RequestParam Long deviceId) {
        return success(service.deviceStatus(deviceId));
    }

    @PostMapping("/config-download")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query-device')")
    public CommonResult<VideoTaskRespVO> configDownload(@RequestParam Long deviceId) {
        return success(service.configDownload(deviceId));
    }

    /** 操作员确认后才把已查询的心跳参数写入档案。 */
    @PutMapping("/apply-basic-config")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query-device') && @ss.hasPermission('iot:video-device:update')")
    public CommonResult<Boolean> applyBasicConfig(@RequestParam String requestId, @RequestParam Long deviceId) {
        service.applyBasicConfig(requestId, deviceId);
        return success(true);
    }

    @PostMapping("/preview")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<VideoSessionRespVO> preview(@Valid @RequestBody VideoRuntimeReqVO req) {
        // 旧页面不会续约，不能先受理再于两分钟后静默停流；系统任务仍用可信服务入口。
        throw com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception(
                com.mlr.module.iot.enums.video.VideoErrorCodeConstants.VIDEO_VIEWER_CLIENT_UPGRADE_REQUIRED);
    }

    /** 当前登录用户按通道和码流申请预览，服务端分配观看租约。 */
    @PostMapping("/viewer/acquire")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<VideoViewerRespVO> acquireViewer(@Valid @RequestBody VideoViewerAcquireReqVO req) {
        return success(service.acquireViewer(req.getChannelId(), req.getStreamProfile(),
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()));
    }

    /** 批量续约只延长当前登录用户自己的有效租约。 */
    @PostMapping("/viewer/renew")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<java.util.List<VideoViewerRespVO>> renewViewers(@Valid @RequestBody VideoViewerRenewReqVO req) {
        return success(service.renewViewers(req.getLeaseIds(),
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()));
    }

    /** 普通退出只释放调用者自己的观看权。 */
    @PostMapping("/viewer/release")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<VideoViewerRespVO> releaseViewer(@Valid @RequestBody VideoViewerLeaseReqVO req) {
        return success(service.releaseViewer(req.getLeaseId(),
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()));
    }

    /** 已授权的当前观看租约可以查看其音视频编码。 */
    @GetMapping("/viewer/tracks")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<java.util.List<java.util.Map<String, Object>>> viewerTracks(@RequestParam String leaseId) {
        return success(service.viewerTracks(leaseId,
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()));
    }

    /** 查询观看状态时重新检查当前身份、租户和通道权限。 */
    @GetMapping("/viewer/session")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<VideoViewerRespVO> viewerSession(@RequestParam String leaseId) {
        return success(service.viewerSession(leaseId,
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()));
    }

    /** 重连前刷新凭据，已释放或过期的租约不能重新取得地址。 */
    @PostMapping("/viewer/play-credential")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<VideoViewerRespVO> viewerPlayCredential(@Valid @RequestBody VideoViewerLeaseReqVO req) {
        return success(service.viewerSession(req.getLeaseId(),
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()));
    }

    /** 物理流失败才获取新代次；过期、主动退出或撤权不会自动重新观看。 */
    @PostMapping("/viewer/recover")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<VideoViewerRespVO> recoverViewer(@Valid @RequestBody VideoViewerLeaseReqVO req) {
        return success(service.recoverViewer(req.getLeaseId(),
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()));
    }

    @PostMapping("/playback")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:playback')")
    public CommonResult<VideoSessionRespVO> playback(@Valid @RequestBody VideoRuntimeReqVO req) {
        return success(browserPlayback(service.playback(req)));
    }

    @PostMapping("/ptz")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:ptz')")
    public CommonResult<VideoTaskRespVO> ptz(@Valid @RequestBody VideoRuntimeReqVO req) {
        return success(service.ptz(req));
    }

    /** 完整前端控制：预置位、巡航、扫描、雨刷、辅助开关、聚焦光圈都走这里。 */
    @PostMapping("/front-end")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:ptz')")
    public CommonResult<VideoTaskRespVO> frontEnd(@Valid @RequestBody VideoPtzReqVO req) {
        return success(service.frontEndControl(req));
    }

    /** 查询通道预置位列表。 */
    @PostMapping("/preset-query")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:ptz')")
    public CommonResult<VideoTaskRespVO> presetQuery(@RequestParam Long channelId) {
        return success(service.presetQuery(channelId));
    }

    /** 设备控制：重启、录像控制、布防撤防、报警复位、强制关键帧、看守位与拉框。 */
    @PostMapping("/device-control")
    @PreAuthorize("@ss.hasPermission('iot:video-device:control')")
    public CommonResult<VideoTaskRespVO> deviceControl(
            @Valid @RequestBody VideoDeviceControlReqVO req) {
        return success(service.deviceControl(req));
    }

    @PostMapping("/record-query")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:record-query')")
    public CommonResult<VideoTaskRespVO> recordQuery(@Valid @RequestBody VideoRuntimeReqVO req) {
        return success(service.recordQuery(req));
    }

    /** 录像下载：按时间段取流并在媒体节点落文件。 */
    @PostMapping("/download")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:download')")
    public CommonResult<VideoSessionRespVO> download(@Valid @RequestBody VideoRuntimeReqVO req) {
        // 管理端只提交下载业务参数；兼容并保留旧客户端显式提交的内部标识。
        if (req.getRequestId() == null) req.setRequestId(java.util.UUID.randomUUID().toString());
        var session = service.download(req);
        // 后台任务没有观看租约，不把短期媒体凭据当成最终下载结果。
        return success(session.getRecordTaskId() == null ? browserPlayback(session) : session);
    }

    /** 回放控制：暂停、恢复、拖动、倍速。 */
    @PostMapping("/playback-control")
    @PreAuthorize(
            "@ss.hasAnyPermissions('iot:video-channel:playback','iot:video-channel:download')")
    public CommonResult<VideoSessionRespVO> playbackControl(
            @RequestParam String sessionId,
            @RequestParam String action,
            @RequestParam(required = false) String value) {
        permission(sessionId);
        return success(browserPlayback(service.playbackControl(sessionId, action, value)));
    }

    @PostMapping("/stop")
    @PreAuthorize(
            "@ss.hasAnyPermissions('iot:video-channel:preview','iot:video-channel:playback','iot:video-channel:download')")
    public CommonResult<VideoSessionRespVO> stop(@RequestParam String sessionId) {
        permission(sessionId);
        return success(service.stop(sessionId));
    }

    @GetMapping("/session")
    @PreAuthorize(
            "@ss.hasAnyPermissions('iot:video-channel:preview','iot:video-channel:playback','iot:video-channel:download','iot:video-channel:broadcast')")
    public CommonResult<VideoSessionRespVO> session(@RequestParam String sessionId) {
        permission(sessionId);
        if ("iot:video-channel:preview".equals(service.requiredPermission(sessionId)))
            return success(service.browserSession(sessionId,
                    com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()).getSession());
        return success(service.browserPlaybackSession(sessionId,
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()));
    }

    @GetMapping("/record-task")
    @PreAuthorize("@ss.hasAnyPermissions('iot:video-channel:download','iot:video-channel:record-query')")
    public CommonResult<VideoSessionRespVO> recordTask(@RequestParam Long taskId) {
        return success(service.recordTask(taskId));
    }

    /** 查询已完成的设备录像文件，沿用录像文件的授权访问入口。 */
    @GetMapping("/record-task/files")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:download')")
    public CommonResult<java.util.List<Long>> recordTaskFiles(@RequestParam Long taskId) {
        return success(service.recordTaskFiles(taskId));
    }

    @PostMapping("/record-task/cancel")
    @PreAuthorize("@ss.hasAnyPermissions('iot:video-channel:download','iot:video-channel:record-query')")
    public CommonResult<Boolean> cancelRecordTask(@RequestParam Long taskId) {
        service.cancelRecordTask(taskId);
        return success(true);
    }

    /** 只有浏览器入口绑定当前用户，内部平台调用不会生成多余播放凭据。 */
    private VideoSessionRespVO browserPlayback(VideoSessionRespVO session) {
        return service.browserPlaybackSession(session.getId(),
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId());
    }

    @GetMapping("/task")
    @PreAuthorize(
            "@ss.hasAnyPermissions('iot:video-device:sync','iot:video-channel:ptz','iot:video-channel:record-query','iot:video-device:query-device','iot:video-device:control','iot:video-channel:broadcast')")
    public CommonResult<VideoTaskRespVO> task(@RequestParam String requestId) {
        permission(requestId);
        return success(service.task(requestId));
    }

    @PostMapping("/device-config")
    @Operation(summary = "下发设备基本参数")
    @PreAuthorize("@ss.hasPermission('iot:video-device:control')")
    public CommonResult<VideoTaskRespVO> deviceConfig(
            @Valid @RequestBody VideoDeviceControlReqVO req) {
        return success(service.deviceConfig(req));
    }

    @PostMapping("/alarm-query")
    @Operation(summary = "查询设备里的历史报警")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query-device')")
    public CommonResult<VideoTaskRespVO> alarmQuery(@Valid @RequestBody VideoAlarmQueryReqVO req) {
        return success(service.alarmQuery(req, req.filters()));
    }

    @PostMapping("/transcode/start")
    @Operation(summary = "为会话开一条转码流")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<java.util.Map<String, String>> transcodeStart(@RequestParam String sessionId, @RequestParam String leaseId) {
        permission(sessionId);
        return success(service.startTranscode(sessionId, leaseId,
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId()));
    }

    @PostMapping("/transcode/stop")
    @Operation(summary = "停止转码流")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<Boolean> transcodeStop(@RequestParam String sessionId, @RequestParam String leaseId) {
        permission(sessionId);
        service.stopTranscode(sessionId, leaseId,
                com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId());
        return success(true);
    }

    @PostMapping("/talk/start")
    @Operation(summary = "发起语音对讲")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:broadcast')")
    public CommonResult<VideoSessionRespVO> talkStart(@RequestParam Long channelId) {
        return success(browserPlayback(talks.start(channelId)));
    }

    @PostMapping("/talk/speak")
    @Operation(summary = "把音频送给对讲中的设备")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:broadcast')")
    public CommonResult<Boolean> talkSpeak(@Valid @RequestBody VideoBroadcastReqVO req) {
        talks.speak(req);
        return success(true);
    }

    @PostMapping("/talk/stop")
    @Operation(summary = "停止语音对讲")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:broadcast')")
    public CommonResult<Boolean> talkStop(@RequestParam Long channelId) {
        talks.stop(channelId);
        return success(true);
    }

    @PostMapping("/broadcast")
    @Operation(summary = "语音广播：把一路推流音频喊到设备")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:broadcast')")
    public CommonResult<VideoTaskRespVO> broadcast(
            @Valid @RequestBody VideoBroadcastReqVO req) {
        return success(broadcasts.broadcast(req));
    }

    @PostMapping("/broadcast-stop")
    @Operation(summary = "停止语音广播")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:broadcast')")
    public CommonResult<VideoTaskRespVO> broadcastStop(@RequestParam String requestId) {
        return success(broadcasts.stop(requestId));
    }

    private void permission(String id) {
        if (!security.hasPermission(service.requiredPermission(id)))
            throw new AccessDeniedException(ErrorCodeConstants.VIDEO_RUNTIME_CONTROLLER_PERMISSION_MESSAGE);
    }
}
