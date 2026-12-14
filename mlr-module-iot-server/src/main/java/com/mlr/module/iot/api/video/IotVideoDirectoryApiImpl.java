package com.mlr.module.iot.api.video;

import com.mlr.framework.apilog.core.annotation.ApiAccessLog;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.api.video.dto.IotFenceVideoSourceRespDTO;
import com.mlr.module.iot.api.video.dto.IotVideoDirectoryChannelRespDTO;
import com.mlr.module.iot.api.video.dto.IotVideoOfflineEventRespDTO;
import com.mlr.module.iot.service.video.channel.IotVideoDirectoryService;
import jakarta.annotation.Resource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.mlr.framework.common.pojo.CommonResult.success;

/** 仓储视频目录和围栏取流入口，按调用账号的租户、企业和岗位数据范围过滤通道。 */
@RestController
@RequestMapping(IotVideoDirectoryApi.PREFIX)
public class IotVideoDirectoryApiImpl implements IotVideoDirectoryApi {

    private static final String VIDEO_READ =
            "@ss.hasPermission('iot:video-channel:query') and @ss.hasPermission('iot:video-channel:preview')";

    @Resource
    private IotVideoDirectoryService directoryService;

    /** {@inheritDoc} */
    @Override
    @PreAuthorize(VIDEO_READ)
    public CommonResult<List<IotVideoDirectoryChannelRespDTO>> list(List<Long> ids) {
        return success(directoryService.list(ids));
    }

    /** {@inheritDoc} */
    @Override
    @PreAuthorize(VIDEO_READ)
    public CommonResult<List<IotVideoDirectoryChannelRespDTO>> visible() {
        return success(directoryService.visible());
    }

    /** {@inheritDoc} */
    @Override
    @PreAuthorize("@ss.hasPermission('iot:video-channel:query')")
    public CommonResult<List<IotVideoOfflineEventRespDTO>> offlineEvents(Long channelId) {
        return success(directoryService.offlineEvents(channelId));
    }

    /** {@inheritDoc} */
    @Override
    @PreAuthorize("@ss.hasPermission('iot:video-channel:query')")
    public CommonResult<IotVideoOfflineEventRespDTO> offlineEvent(Long channelId, Long eventId) {
        return success(directoryService.offlineEvent(channelId, eventId));
    }

    /** {@inheritDoc} */
    @Override
    @ApiAccessLog(enable = false)
    @PreAuthorize(VIDEO_READ + " and @ss.hasPermission('safety:fence:configure')")
    public CommonResult<IotFenceVideoSourceRespDTO> fenceSource(Long id) {
        return success(directoryService.fenceSource(id));
    }

}
