package com.mlr.module.iot.controller.admin.video.alarm;

import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmHandleReqVO;
import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.apilog.core.annotation.ApiAccessLog;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmPlaybackRespVO;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmPageReqVO;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmRespVO;
import com.mlr.module.iot.service.video.alarm.VideoAlarmService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;

import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** 视频告警查询与处置；告警只能由接入侧写入，页面不提供新增。 */
@Tag(name = "管理后台 - 视频告警")
@RestController
@Validated
@RequestMapping("/iot/video/alarm")
public class VideoAlarmController {

    @Resource private com.mlr.module.iot.service.video.alarm.VideoAlarmClipService clips;
    @Resource private VideoAlarmService service;
    @Resource private com.mlr.module.iot.service.video.runtime.VideoRuntimeService runtime;
    @Resource private com.mlr.module.iot.service.video.snapshot.VideoSnapshotAccess snapshotAccess;

    private VideoAlarmRespVO response(com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO row) {
        var result = BeanUtils.toBean(row, VideoAlarmRespVO.class);
        result.setSnapshotUrl(snapshotAccess.url(row.getSnapshotUrl(), "ALARM", row.getId()));
        return result;
    }

    @GetMapping("/page")
    @Operation(summary = "分页查询视频告警")
    @PreAuthorize("@ss.hasPermission('iot:video-alarm:query')")
    public CommonResult<PageResult<VideoAlarmRespVO>> page(@Valid VideoAlarmPageReqVO req) {
        var page = service.page(req);
        return success(new PageResult<>(page.getList().stream().map(this::response).toList(), page.getTotal()));
    }

    @GetMapping("/get")
    @Operation(summary = "查看视频告警")
    @PreAuthorize("@ss.hasPermission('iot:video-alarm:query')")
    public CommonResult<VideoAlarmRespVO> get(@RequestParam("id") Long id) {
        return success(response(service.get(id)));
    }

    /** 服务层按云录像查询权限裁剪索引，设备取流仍走独立授权。 */
    @GetMapping("/playback")
    @Operation(summary = "查询告警事发时间窗与可回放的录像")
    @PreAuthorize("@ss.hasPermission('iot:video-alarm:query') && "
            + "@ss.hasAnyPermissions('iot:video-record:query','iot:video-channel:playback')")
    public CommonResult<VideoAlarmPlaybackRespVO> playback(@RequestParam("id") Long id) {
        return success(service.playback(id));
    }

    /** 复用查询录像的授权，短片只发给当前用户，禁止共享缓存和响应体日志。 */
    @GetMapping("/clip")
    @ApiAccessLog(responseEnable = false)
    @Operation(summary = "获取当前告警的云录像短片")
    @PreAuthorize("@ss.hasPermission('iot:video-alarm:query') && @ss.hasPermission('iot:video-record:query')")
    public org.springframework.http.ResponseEntity<byte[]> clip(@RequestParam("id") Long id,
            @RequestParam("recordId") Long recordId) {
        return org.springframework.http.ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .contentType(MediaType.parseMediaType("video/mp4")).body(clips.clip(id, recordId));
    }

    @PostMapping(value = "/handle", params = "id")
    @ApiAccessLog(requestEnable = false)
    @Operation(summary = "标记告警已处置")
    @PreAuthorize("@ss.hasPermission('iot:video-alarm:handle')")
    public CommonResult<Boolean> handle(
            @RequestParam("id") Long id,
            @RequestParam(value = "remark", required = false) String remark) {
        service.handle(id, remark);
        return success(true);
    }

    @PostMapping(value = "/handle", params = "!id", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ApiAccessLog(requestEnable = false)
    @Operation(summary = "提交视频告警处置说明")
    @PreAuthorize("@ss.hasPermission('iot:video-alarm:handle')")
    public CommonResult<Boolean> handleJson(@Valid @RequestBody VideoAlarmHandleReqVO request) {
        service.handle(request.getId(), request.getRemark());
        return success(true);
    }


    /** 人工转发既有告警，避免设备告警回流后重复自动转发。 */
    @PostMapping("/forward")
    @PreAuthorize("@ss.hasPermission('iot:video-alarm:query') && @ss.hasPermission('iot:video-alarm:handle')")
    public CommonResult<Boolean> forward(@RequestParam Long id, @RequestParam Long deviceId) {
        runtime.forwardAlarm(service.get(id), deviceId);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除视频告警")
    @PreAuthorize("@ss.hasPermission('iot:video-alarm:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        service.delete(id);
        return success(true);
    }
}
