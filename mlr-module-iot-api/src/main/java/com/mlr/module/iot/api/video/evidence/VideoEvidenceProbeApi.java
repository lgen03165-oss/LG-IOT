package com.mlr.module.iot.api.video.evidence;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.api.video.evidence.dto.VideoEvidenceProbeReqDTO;
import com.mlr.module.iot.api.video.evidence.dto.VideoEvidenceProbeRespDTO;
import com.mlr.module.iot.enums.ApiConstants;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;

/**
 * 视频平台 RPC：影像证据查「这台摄像头这段时间有没有录像」
 *
 * <p>给仓储等业务服务用：业务事件只知道「设备号 + 通道号 + 时间段」，由这里回答
 * 视频平台里找不找得到这路通道、设备和通道在不在线、这段时间平台存了哪些录像片段。
 * 回放本身仍走已有的 {@code POST /iot/video/runtime/playback}（channelId, startTime, endTime），
 * 这里只回 channelId 给调用方去拼，不另开回放入口，也不碰视频会话与租约。
 *
 * <p>只读：不建会话、不下发设备指令、不写任何表。
 */
@FeignClient(name = VideoEvidenceProbeApi.NAME)
public interface VideoEvidenceProbeApi {

    /** 视频平台服务名，须与 iot-server 的 spring.application.name 一致 */
    String NAME = "iot-server";

    String PREFIX = ApiConstants.PREFIX + "/video/evidence";

    /**
     * 批量探查：每项按「设备号 + 通道号 + 时间段」回答一次，返回顺序与请求一致。
     */
    @PostMapping(PREFIX + "/probe")
    CommonResult<List<VideoEvidenceProbeRespDTO>> probe(@RequestBody VideoEvidenceProbeReqDTO req);

}
