package com.mlr.module.iot.controller.admin.video.runtime;

import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoMobileTalkPublishReqVO;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoMobileTalkStartReqVO;
import static com.mlr.framework.common.pojo.CommonResult.success;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO;
import com.mlr.module.iot.service.video.runtime.VideoMobileTalkService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** APP本人麦克风对讲；每次续约、操作均重新鉴权。 */
@RestController
@Validated
@RequiredArgsConstructor
@RequestMapping("/iot/video/runtime/mobile-talk")
@PreAuthorize("@ss.hasPermission('iot:video-channel:broadcast')")
public class VideoMobileTalkController {
    private final VideoMobileTalkService service;
    /** 受理本人对讲申请。现行客户端只提交通道，兼容已安装旧包的请求编号。 */
    @PostMapping("/start")
    public CommonResult<VideoSessionRespVO> start(@Valid @RequestBody VideoMobileTalkStartReqVO req) {
        return success(service.start(req.getChannelId(), req.getRequestId()));
    }
    /** PC 管理端一次对讲申请由服务端生成内部标识，复用本人会话约束。 */
    @PostMapping("/browser-start")
    public CommonResult<VideoSessionRespVO> browserStart(@RequestParam @Positive Long channelId) {
        return success(service.start(channelId, null));
    }

    @GetMapping("/session")
    public CommonResult<VideoSessionRespVO> session(@RequestParam @Pattern(regexp="[a-f0-9]{32}") String sessionId) { return success(service.status(sessionId)); }
    @PostMapping("/renew")
    public CommonResult<VideoSessionRespVO> renew(@RequestParam @Pattern(regexp="[a-f0-9]{32}") String sessionId) { return success(service.renew(sessionId)); }
    @PostMapping("/publish")
    public CommonResult<String> publish(@Valid @RequestBody VideoMobileTalkPublishReqVO req) { return success(service.publish(req.getSessionId(), req.getSdp())); }
    @PostMapping("/listen")
    public CommonResult<String> listen(@Valid @RequestBody VideoMobileTalkPublishReqVO req) { return success(service.listen(req.getSessionId(), req.getSdp())); }
    @PostMapping("/speak")
    public CommonResult<VideoSessionRespVO> speak(@RequestParam @Pattern(regexp="[a-f0-9]{32}") String sessionId) { return success(service.speak(sessionId)); }
    @PostMapping("/stop")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<VideoSessionRespVO> stop(@RequestParam @Pattern(regexp="[a-f0-9]{32}") String sessionId) { return success(service.stop(sessionId)); }
    /** 对讲目标为已登记通道，旧包提供的请求编号仅用于识别历史重复申请。 */
}
