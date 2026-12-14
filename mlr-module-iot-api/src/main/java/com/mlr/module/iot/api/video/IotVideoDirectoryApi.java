package com.mlr.module.iot.api.video;

import com.mlr.module.iot.api.video.dto.IotVideoDirectoryChannelRespDTO;
import com.mlr.module.iot.api.video.dto.IotVideoOfflineEventRespDTO;
import com.mlr.module.iot.api.video.dto.IotFenceVideoSourceRespDTO;
import com.mlr.framework.common.pojo.CommonResult;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 仓储使用的视频目录及围栏取流契约，按当前后台用户的企业及部门权限核验通道。
 */
@FeignClient(name = "iot-server", path = IotVideoDirectoryApi.PREFIX)
public interface IotVideoDirectoryApi {

    String PREFIX = "/rpc-api/iot/video-directory";

    /** 透传当前后台用户身份，按其租户、企业和部门范围查询可查看和预览的指定通道。 */
    @GetMapping("/list")
    CommonResult<List<IotVideoDirectoryChannelRespDTO>> list(@RequestParam("ids") List<Long> ids);

    /** 按实时监控的通道范围返回当前用户可查看的摄像头，包含离线通道。 */
    @GetMapping("/visible")
    CommonResult<List<IotVideoDirectoryChannelRespDTO>> visible();

    /** 返回当前账号可见通道最近的真实心跳超时事件。 */
    @GetMapping("/offline-events")
    CommonResult<List<IotVideoOfflineEventRespDTO>> offlineEvents(@RequestParam("channelId") Long channelId);

    /** 在同一通道内按主键重新校验原事件，查不到时返回空。 */
    @GetMapping("/offline-event")
    CommonResult<IotVideoOfflineEventRespDTO> offlineEvent(@RequestParam("channelId") Long channelId,
                                                           @RequestParam("eventId") Long eventId);

    /** 为当前用户有权配置围栏的摄像头签发内部分析视频源，只供仓储服务调用。 */
    @GetMapping("/fence-source")
    CommonResult<IotFenceVideoSourceRespDTO> fenceSource(@RequestParam("id") Long id);
}
