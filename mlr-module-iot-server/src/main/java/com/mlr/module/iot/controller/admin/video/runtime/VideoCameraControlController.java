package com.mlr.module.iot.controller.admin.video.runtime;

import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoCameraChannelReqVO;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoCameraPatrolReqVO;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoCameraPresetSaveReqVO;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoCameraPresetTargetReqVO;
import static com.mlr.framework.common.pojo.CommonResult.success;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.service.video.camera.VideoCameraControls;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** 沿原云台权限办理设备常看位置与单次巡视，不向APP提供设备地址或管理凭据。 */
@RestController
@Validated
@RequiredArgsConstructor
@RequestMapping("/iot/video/runtime/camera")
@PreAuthorize("@ss.hasPermission('iot:video-channel:ptz')")
public class VideoCameraControlController {
    private final VideoCameraControls controls;
    @PostMapping("/action/{action}")
    public CommonResult<Boolean> action(@PathVariable String action, @Valid @RequestBody VideoCameraChannelReqVO req) { controls.action(req.getChannelId(), action); return success(true); }
    @GetMapping("/state")
    public CommonResult<VideoCameraControls.State> state(@RequestParam Long channelId) { return success(controls.state(channelId)); }
    @PutMapping("/preset")
    public CommonResult<Boolean> savePreset(@Valid @RequestBody VideoCameraPresetSaveReqVO req) { controls.savePreset(req.getChannelId(), req.getId(), req.getName()); return success(true); }
    @PostMapping("/preset/goto")
    public CommonResult<Boolean> gotoPreset(@Valid @RequestBody VideoCameraPresetTargetReqVO req) { controls.preset(req.getChannelId(), req.getId(), false); return success(true); }
    @DeleteMapping("/preset")
    public CommonResult<Boolean> deletePreset(@RequestParam Long channelId, @RequestParam int id) { controls.preset(channelId, id, true); return success(true); }
    @PutMapping("/patrol")
    public CommonResult<Boolean> savePatrol(@Valid @RequestBody VideoCameraPatrolReqVO req) { controls.savePatrol(req.getChannelId(), req.getPoints()); return success(true); }
    @PostMapping("/patrol/start")
    public CommonResult<Boolean> start(@Valid @RequestBody VideoCameraChannelReqVO req) { controls.patrol(req.getChannelId(), true); return success(true); }
    @PostMapping("/patrol/stop")
    public CommonResult<Boolean> stop(@Valid @RequestBody VideoCameraChannelReqVO req) { controls.patrol(req.getChannelId(), false); return success(true); }
}
