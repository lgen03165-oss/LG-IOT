package com.mlr.module.iot.service.video.organization;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.dal.dataobject.video.organization.VideoOrganizationDO;
import com.mlr.module.iot.controller.admin.video.organization.vo.*;
import java.util.List;
/** 视频组织业务接口。 */
public interface VideoOrganizationService {
    VideoOrganizationDO get(Long id);
    PageResult<VideoOrganizationDO> page(VideoOrganizationPageReqVO req);
    Long create(VideoOrganizationSaveReqVO req);
    void update(VideoOrganizationSaveReqVO req);
    void delete(Long id);
    List<VideoOrganizationDO> simpleList(String kind);

    /** 树的一层：传空上级表示根层。 */
    List<VideoOrganizationDO> children(String kind, Long parentId);

    /** 从根到本节点的路径，用于面包屑与定位。 */
    List<VideoOrganizationDO> path(Long id);

    /** 批量把通道挂到组织下；组织主键为空表示解除挂接。 */
    int mountChannels(String kind, Long organizationId, List<Long> channelIds);

    /** 按国标设备批量挂接：该设备下的全部通道一起挂或一起解。 */
    int mountByDevice(String kind, Long organizationId, Long deviceId);

    /** 从通道上报的行政区划编码补建区划节点，返回新建数量。 */
    int syncRegionsFromChannels();

    /** 从通道上报的业务分组编码补建分组节点，返回新建数量。 */
    int syncGroupsFromChannels();
}
