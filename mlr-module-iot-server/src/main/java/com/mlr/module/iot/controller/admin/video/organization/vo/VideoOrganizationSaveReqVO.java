package com.mlr.module.iot.controller.admin.video.organization.vo;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;
import java.util.List;
/** 保存视频组织，不接受租户及审计字段。 */
@Data
public class VideoOrganizationSaveReqVO {
    /** 记录主键。 */
    private Long id;
    /** 父组织主键，NULL为根节点。 */
    private Long parentId;
    @NotBlank @Pattern(regexp = "GROUP|REGION")
    /** 组织类型GROUP分组、REGION区域。 */
    private String kind;
    @NotBlank @Size(max = 64)
    /** 组织编码。 */
    private String code;
    @NotBlank @Size(max = 255)
    /** 名称。 */
    private String name;
    @NotNull @Min(0)
    /** 显示排序，非负整数。 */
    private Integer sort;
}
