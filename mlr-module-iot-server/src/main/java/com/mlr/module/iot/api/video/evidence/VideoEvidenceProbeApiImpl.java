package com.mlr.module.iot.api.video.evidence;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.api.video.evidence.dto.VideoEvidenceProbeReqDTO;
import com.mlr.module.iot.api.video.evidence.dto.VideoEvidenceProbeRespDTO;
import com.mlr.module.iot.service.video.evidence.VideoEvidenceProbeService;
import jakarta.annotation.Resource;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.mlr.framework.common.pojo.CommonResult.success;

/**
 * 影像证据探查 RPC 实现：服务间调用，租户随调用方请求头传入
 */
@RestController
@Validated
public class VideoEvidenceProbeApiImpl implements VideoEvidenceProbeApi {

    @Resource
    private VideoEvidenceProbeService videoEvidenceProbeService;

    @Override
    public CommonResult<List<VideoEvidenceProbeRespDTO>> probe(VideoEvidenceProbeReqDTO req) {
        return success(videoEvidenceProbeService.probe(req));
    }

}
