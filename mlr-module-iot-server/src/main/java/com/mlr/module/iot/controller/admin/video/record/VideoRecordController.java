package com.mlr.module.iot.controller.admin.video.record;

import com.mlr.module.iot.controller.admin.video.record.vo.VideoTimelineClipRespVO;
import com.mlr.module.iot.constants.ErrorCodeConstants;

import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.controller.admin.video.record.vo.VideoRecordPageReqVO;
import com.mlr.module.iot.controller.admin.video.record.vo.VideoRecordRespVO;
import com.mlr.module.iot.service.video.record.VideoRecordService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** 云录像：查询、播放、收藏与删除；索引只能由媒体节点回调写入，页面不提供新增。 */
@Tag(name = "管理后台 - 云录像")
@RestController
@Validated
@RequestMapping("/iot/video/record")
public class VideoRecordController {

    @Resource private VideoRecordService service;

    @GetMapping("/page")
    @Operation(summary = "分页查询云录像")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public CommonResult<PageResult<VideoRecordRespVO>> page(@Valid VideoRecordPageReqVO req) {
        return success(BeanUtils.toBean(service.page(req), VideoRecordRespVO.class));
    }

    @GetMapping("/get")
    @Operation(summary = "查看云录像")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public CommonResult<VideoRecordRespVO> get(@RequestParam("id") Long id) {
        return success(BeanUtils.toBean(service.get(id), VideoRecordRespVO.class));
    }

    /** 默认签发 HTTPS 地址，支持登录网关的客户端可声明接受同源受控路径。 */
    @GetMapping("/play-url")
    @Operation(summary = "获取云录像播放地址")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public CommonResult<String> playUrl(@RequestParam("id") Long id,
            @RequestParam(value = "allowGateway", defaultValue = "false") Boolean allowGateway) {
        return success(service.playUrl(id, Boolean.TRUE.equals(allowGateway)));
    }

    @PostMapping("/collect")
    @Operation(summary = "收藏或取消收藏云录像")
    @PreAuthorize("@ss.hasPermission('iot:video-record:collect')")
    public CommonResult<Boolean> collect(
            @RequestParam("id") Long id, @RequestParam("collected") Boolean collected) {
        service.collect(id, Boolean.TRUE.equals(collected));
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除云录像")
    @PreAuthorize("@ss.hasPermission('iot:video-record:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        service.delete(id);
        return success(true);
    }

    /** 手动开始云端录像：要求通道当前正在播。 */
    @PostMapping("/start")
    @Operation(summary = "开始云端录像")
    @PreAuthorize("@ss.hasPermission('iot:video-record:collect')")
    public CommonResult<Boolean> start(@RequestParam Long channelId) {
        service.startManualRecord(channelId);
        return success(true);
    }

    /** 当前通道的手动云录像状态；不将计划录像当成手动录制。 */
    @GetMapping("/status")
    @PreAuthorize("@ss.hasPermission('iot:video-record:collect')")
    public CommonResult<Boolean> status(@RequestParam Long channelId) { return success(service.manualRecordingStatus(channelId)); }

    /** 停止云端录像；文件在录像完成回调里入索引。 */
    @PostMapping("/stop")
    @Operation(summary = "停止云端录像")
    @PreAuthorize("@ss.hasPermission('iot:video-record:collect')")
    public CommonResult<Boolean> stop(@RequestParam Long channelId) {
        service.stopManualRecord(channelId);
        return success(true);
    }

    /** 某月有录像的日期，用于日历打点。 */
    @GetMapping("/dates")
    @Operation(summary = "查询有录像的日期")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public CommonResult<java.util.List<String>> dates(
            @RequestParam(required = false) Long channelId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        if (year == null || month == null) throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_RECORD_CONTROLLER_DATES_MESSAGE);
        return success(service.recordDates(channelId, year, month));
    }

    /** 日时间轴只提供片段主键和起止时间，不返回媒体节点地址。 */
    @GetMapping("/timeline")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public CommonResult<java.util.List<VideoTimelineClipRespVO>> timeline(
            @RequestParam Long channelId,
            @RequestParam @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
            java.time.LocalDate day) {
        return success(service.dayTimeline(channelId, day).stream()
                .map(row -> new VideoTimelineClipRespVO(row.getId(), row.getStartTime(), row.getEndTime()))
                .toList());
    }

    /** 录像日期范围内的可播放时间段。 */

    /** 把录像文件加载成一路可播的流，返回全协议播放地址。 */
    @PostMapping("/load")
    @Operation(summary = "加载录像生成回放流")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public CommonResult<java.util.Map<String, String>> load(@RequestParam Long id) {
        return success(service.loadRecord(id));
    }

    /** 云录像回放拖动，stamp 为相对文件起点的毫秒数。 */
    @PostMapping("/seek")
    @Operation(summary = "云录像回放拖动")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public CommonResult<Boolean> seek(@RequestParam Long id, @RequestParam Long stamp) {
        if (stamp == null) throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_RECORD_CONTROLLER_SEEK_MESSAGE);
        service.seekRecord(id, stamp);
        return success(true);
    }

    /** 云录像回放倍速。 */
    @PostMapping("/speed")
    @Operation(summary = "云录像回放倍速")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public CommonResult<Boolean> speed(@RequestParam Long id, @RequestParam Double speed) {
        if (speed == null) throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_RECORD_CONTROLLER_SPEED_MESSAGE);
        service.speedRecord(id, speed);
        return success(true);
    }

    /** 按时间段打包下载；需要媒体节点旁部署录像助手。 */
    @PostMapping("/zip")
    @Operation(summary = "提交时间段下载任务")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public CommonResult<String> downloadTask(
            @RequestParam Long channelId,
            @RequestParam @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
                    java.time.LocalDateTime startTime,
            @RequestParam @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
                    java.time.LocalDateTime endTime) {
        return success(service.createDownloadTask(channelId, startTime, endTime));
    }

    /** 查下载任务进度；任务由录像助手异步执行，完成后才有下载地址。 */
    @GetMapping("/download-task/list")
    @Operation(summary = "录像下载任务进度")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public CommonResult<java.util.List<java.util.Map<String, Object>>> downloadTasks(
            @RequestParam Long mediaServerId,
            @RequestParam(required = false) String taskId,
            @RequestParam(required = false) Boolean ended) {
        return success(service.downloadTasks(mediaServerId, taskId, ended));
    }

    /** 录像索引自查：列出索引侧的问题，只报不删。 */
    @GetMapping("/reconcile")
    @Operation(summary = "录像索引自查")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:query')")
    public CommonResult<java.util.Map<String, java.util.List<String>>> reconcile(
            @RequestParam Long mediaServerId) {
        return success(service.reconcileFiles(mediaServerId));
    }
}
