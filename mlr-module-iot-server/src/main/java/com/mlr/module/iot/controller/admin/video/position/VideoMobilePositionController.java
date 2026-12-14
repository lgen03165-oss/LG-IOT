package com.mlr.module.iot.controller.admin.video.position;

import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.controller.admin.video.position.vo.VideoMobilePositionPageReqVO;
import com.mlr.module.iot.controller.admin.video.position.vo.VideoMobilePositionRespVO;
import com.mlr.module.iot.service.video.position.VideoMobilePositionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

/** 移动位置轨迹查询；轨迹只能由接入侧写入。 */
@Tag(name = "管理后台 - 视频移动位置")
@RestController
@Validated
@RequestMapping("/iot/video/position")
public class VideoMobilePositionController {

    @Resource private VideoMobilePositionService service;
    @Resource private com.mlr.module.iot.service.video.runtime.VideoRuntimeService runtime;

    @GetMapping("/page")
    @Operation(summary = "分页查询移动位置")
    @PreAuthorize("@ss.hasPermission('iot:video-position:query')")
    public CommonResult<PageResult<VideoMobilePositionRespVO>> page(
            @Valid VideoMobilePositionPageReqVO req) {
        return success(BeanUtils.toBean(service.page(req), VideoMobilePositionRespVO.class));
    }

    @GetMapping("/track")
    @Operation(summary = "查询通道轨迹")
    @PreAuthorize("@ss.hasPermission('iot:video-position:query')")
    public CommonResult<List<VideoMobilePositionRespVO>> track(
            @RequestParam("channelId") Long channelId,
            @RequestParam("startTime") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    LocalDateTime startTime,
            @RequestParam("endTime") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    LocalDateTime endTime) {
        return success(
                BeanUtils.toBean(
                        service.track(channelId, startTime, endTime),
                        VideoMobilePositionRespVO.class));
    }

    /** 向设备问一次当前位置；结果按位置上报的链路入库，页面轮询任务号取。 */
    @PostMapping("/query")
    @Operation(summary = "查询通道当前位置")
    @PreAuthorize("@ss.hasPermission('iot:video-position:query')")
    public CommonResult<com.mlr.module.iot.controller.admin.video.runtime.vo.VideoTaskRespVO> query(
            @RequestParam Long channelId) {
        return success(runtime.positionQuery(channelId));
    }

    /** 坐标换算：设备报的多是 WGS84，画到国内地图上要转 GCJ02。 */
    @GetMapping("/convert")
    @Operation(summary = "坐标系换算")
    @PreAuthorize("@ss.hasPermission('iot:video-position:query')")
    public CommonResult<java.util.Map<String, java.math.BigDecimal>> convert(
            @RequestParam java.math.BigDecimal longitude,
            @RequestParam java.math.BigDecimal latitude,
            @RequestParam String from,
            @RequestParam String to) {
        java.math.BigDecimal[] value =
                com.mlr.module.iot.service.video.position.VideoCoordinateUtils.convert(
                        longitude, latitude, from, to);
        return success(java.util.Map.of("longitude", value[0], "latitude", value[1]));
    }
}
