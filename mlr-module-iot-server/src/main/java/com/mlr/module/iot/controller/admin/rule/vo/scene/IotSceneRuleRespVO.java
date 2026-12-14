package com.mlr.module.iot.controller.admin.rule.vo.scene;

import com.mlr.module.iot.dal.dataobject.rule.IotSceneRuleDO;
import org.apache.fesod.sheet.annotation.ExcelIgnoreUnannotated;
import org.apache.fesod.sheet.annotation.ExcelProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "管理后台 - IoT 场景联动 Response VO")
@Data
@ExcelIgnoreUnannotated
public class IotSceneRuleRespVO {

    @Schema(description = "场景编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "15865")
    private Long id;

    @Schema(description = "场景名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "赵六")
    @ExcelProperty("场景名称")
    private String name;

    @Schema(description = "场景描述", example = "你猜")
    @ExcelProperty("场景描述")
    private String description;

    @Schema(description = "场景状态", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @ExcelProperty("状态")
    private Integer status;

    @Schema(description = "触发器数组", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<IotSceneRuleDO.Trigger> triggers;

    @Schema(description = "执行器数组", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<IotSceneRuleDO.Action> actions;

    @Schema(description = "最后触发时间")
    @ExcelProperty("最后触发时间")
    private LocalDateTime lastTriggerTime;

    @Schema(description = "创建时间", requiredMode = Schema.RequiredMode.REQUIRED)
    @ExcelProperty("创建时间")
    private LocalDateTime createTime;

}
