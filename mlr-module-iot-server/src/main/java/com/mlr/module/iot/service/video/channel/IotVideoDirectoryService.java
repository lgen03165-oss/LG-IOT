package com.mlr.module.iot.service.video.channel;

import com.mlr.module.iot.api.video.dto.IotFenceVideoSourceRespDTO;
import com.mlr.module.iot.api.video.dto.IotVideoDirectoryChannelRespDTO;
import com.mlr.module.iot.api.video.dto.IotVideoOfflineEventRespDTO;

import java.util.List;

/** 为已鉴权的仓储调用提供视频目录及围栏取流，查询始终受当前管理员的数据范围约束。 */
public interface IotVideoDirectoryService {

    /** 从指定通道中返回当前账号可见且可预览的叶子通道。 */
    List<IotVideoDirectoryChannelRespDTO> list(List<Long> ids);

    /** 查询当前账号的所有可预览叶子通道，供仓储选择绑定。 */
    List<IotVideoDirectoryChannelRespDTO> visible();

    /** 按当前租户和部门范围查询已绑定通道可见的原离线事件。 */
    List<IotVideoOfflineEventRespDTO> offlineEvents(Long channelId);

    /** 在同一授权通道内按事件主键查询。 */
    IotVideoOfflineEventRespDTO offlineEvent(Long channelId, Long eventId);

    /** 为当前账号可访问的叶子通道生成供围栏分析端使用的取流凭证。 */
    IotFenceVideoSourceRespDTO fenceSource(Long id);

}
