package com.mlr.module.iot.controller.admin.video.source;

import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO;
import com.mlr.module.iot.controller.admin.video.source.vo.*;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamProxyDO;
import com.mlr.module.iot.service.video.source.VideoStreamSourceService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 拉流代理管理。 */
@Tag(name = "管理后台 - 视频拉流代理")
@RestController
@RequiredArgsConstructor
@RequestMapping("/iot/video/stream-proxy")
public class VideoStreamProxyController {

    private final VideoStreamSourceService service;

    @PostMapping("/create")
    @Operation(summary = "创建拉流代理")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-proxy:create')")
    public CommonResult<Long> create(@Valid @RequestBody VideoStreamProxySaveReqVO req) {
        return success(service.createStreamProxy(req));
    }

    @PutMapping("/update")
    @Operation(summary = "更新拉流代理")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-proxy:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody VideoStreamProxySaveReqVO req) {
        service.updateStreamProxy(req);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除拉流代理")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-proxy:delete')")
    public CommonResult<Boolean> delete(@RequestParam Long id) {
        service.deleteStreamProxy(id);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "查询拉流代理")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-proxy:query')")
    public CommonResult<VideoStreamProxyRespVO> get(@RequestParam Long id) {
        return success(VideoStreamProxyRespVO.from(service.getStreamProxy(id)));
    }

    @GetMapping("/page")
    @Operation(summary = "分页查询拉流代理")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-proxy:query')")
    public CommonResult<PageResult<VideoStreamProxyRespVO>> page(
            @Valid VideoStreamProxyPageReqVO req) {
        PageResult<VideoStreamProxyDO> page = service.getStreamProxyPage(req);
        return success(
                new PageResult<>(
                        page.getList().stream().map(VideoStreamProxyRespVO::from).toList(),
                        page.getTotal()));
    }

    @PostMapping("/start")
    @Operation(summary = "开始拉流")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-proxy:update')")
    public CommonResult<Boolean> start(@RequestParam Long id) {
        service.startStreamProxy(id);
        return success(true);
    }

    @PostMapping("/stop")
    @Operation(summary = "停止拉流")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-proxy:update')")
    public CommonResult<Boolean> stop(@RequestParam Long id) {
        service.stopStreamProxy(id);
        return success(true);
    }

    @PostMapping("/play")
    @Operation(summary = "播放拉流代理")
    @PreAuthorize("@ss.hasPermission('iot:video-stream-proxy:play')")
    public CommonResult<VideoSessionRespVO> play(@RequestParam Long id) {
        return success(service.play("PROXY", id));
    }
}
