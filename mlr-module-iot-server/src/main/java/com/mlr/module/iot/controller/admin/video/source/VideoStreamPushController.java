package com.mlr.module.iot.controller.admin.video.source;

import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO;
import com.mlr.module.iot.controller.admin.video.source.vo.*;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamPushDO;
import com.mlr.module.iot.service.video.source.VideoStreamSourceService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 外部推流来源管理。 */
@Tag(name = "管理后台 - 视频推流来源")
@RestController
@RequiredArgsConstructor
@RequestMapping("/iot/video/stream-push")
public class VideoStreamPushController {

    private final VideoStreamSourceService service;

    @PostMapping("/create")
    @Operation(summary = "创建推流来源")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-push:create')")
    public CommonResult<Long> create(@Valid @RequestBody VideoStreamPushSaveReqVO req) {
        return success(service.createStreamPush(req));
    }

    @PutMapping("/update")
    @Operation(summary = "更新推流来源")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-push:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody VideoStreamPushSaveReqVO req) {
        service.updateStreamPush(req);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除推流来源")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-push:delete')")
    public CommonResult<Boolean> delete(@RequestParam Long id) {
        service.deleteStreamPush(id);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "查询推流来源")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-push:query')")
    public CommonResult<VideoStreamPushRespVO> get(@RequestParam Long id) {
        return success(VideoStreamPushRespVO.from(service.getStreamPush(id)));
    }

    @GetMapping("/page")
    @Operation(summary = "分页查询推流来源")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-push:query')")
    public CommonResult<PageResult<VideoStreamPushRespVO>> page(
            @Valid VideoStreamPushPageReqVO req) {
        PageResult<VideoStreamPushDO> page = service.getStreamPushPage(req);
        return success(
                new PageResult<>(
                        page.getList().stream().map(VideoStreamPushRespVO::from).toList(),
                        page.getTotal()));
    }

    @PostMapping("/stop")
    @Operation(summary = "断开推流")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-push:update')")
    public CommonResult<Boolean> stop(@RequestParam Long id) {
        service.stopStreamPush(id);
        return success(true);
    }

    @PostMapping("/play")
    @Operation(summary = "播放推流来源")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-push:play')")
    public CommonResult<VideoSessionRespVO> play(@RequestParam Long id) {
        return success(service.play("PUSH", id));
    }
}
