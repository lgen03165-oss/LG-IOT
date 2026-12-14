package com.mlr.module.iot.controller.admin.video.organization.vo;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;
/** 视频组织响应，不暴露租户内部信息或媒体文件系统路径。 */
@Data
public class VideoOrganizationRespVO {
    /** 记录主键。 */
    private Long id;
    /** 父组织主键，NULL为根节点。 */
    private Long parentId;
    /** 组织类型GROUP分组、REGION区域。 */
    private String kind;
    /** 组织编码。 */
    private String code;
    /** 名称。 */
    private String name;
    /** 显示排序，非负整数。 */
    private Integer sort;
    /** 创建时间。 */
    private LocalDateTime createTime;
}
