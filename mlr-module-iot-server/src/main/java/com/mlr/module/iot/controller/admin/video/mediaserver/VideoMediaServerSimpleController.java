package com.mlr.module.iot.controller.admin.video.mediaserver;

import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerSimpleRespVO;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.annotation.Resource;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理后台 - 可选媒体节点。
 *
 * <p>供租户在编辑视频设备时选择承载媒体的节点。只返回编码、名称与可用状态，
 * 不返回管理地址、端口与密钥，避免把平台运维信息暴露给租户。
 */
@Tag(name = "管理后台 - 可选媒体节点")
@RestController
@RequestMapping("/iot/video/media-server")
public class VideoMediaServerSimpleController {

    @Resource private VideoMediaServerService service;

    /** 读取全部启用节点，默认节点排在最前。 */
    @GetMapping("/simple-list")
    @Operation(summary = "获取可选媒体节点列表")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query')")
    public CommonResult<List<VideoMediaServerSimpleRespVO>> simpleList() {
        return success(
                service.getEnabledMediaServers().stream()
                        .map(VideoMediaServerSimpleRespVO::from)
                        .toList());
    }
}
