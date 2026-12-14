package com.mlr.module.iot.controller.admin.alert.vo.recrod;

import com.mlr.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static com.mlr.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

@Schema(description = "管理后台 - IoT 告警记录分页 Request VO")
@Data
public class IotAlertRecordPageReqVO extends PageParam {

    @Schema(description = "告警配置编号", example = "29320")
    private Long configId;

    @Schema(description = "告警级别", example = "1")
    private Integer configLevel;

    @Schema(description = "产品编号", example = "2050")
    private Long productId;

    @Schema(description = "设备编号", example = "21727")
    private String deviceId;

    /** 共用产品按有效设备的注册名划分告警，未传时保留原查询范围。 */
    @Schema(description = "设备注册名的字面前缀", example = "uws-")
    @Pattern(regexp = "[a-zA-Z0-9-]{1,32}", message = "设备注册名前缀只允许字母、数字或连字符")
    private String deviceNamePrefix;

    @Schema(description = "是否处理", example = "true")
    private Boolean processStatus;

    @Schema(description = "创建时间")
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    private LocalDateTime[] createTime;

}
