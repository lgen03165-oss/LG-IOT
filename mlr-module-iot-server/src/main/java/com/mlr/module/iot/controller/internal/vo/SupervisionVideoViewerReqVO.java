package com.mlr.module.iot.controller.internal.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import com.mlr.framework.common.pojo.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/** 集控播放器的会话操作参数。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SupervisionVideoViewerReqVO {

    private String channelId;

    private String userId;

    private String leaseId;

    private String clientId;

    private String requestId;

    private String authority;

}
