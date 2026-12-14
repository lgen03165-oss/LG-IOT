package com.mlr.module.iot.api.video.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 企业可访问的视频通道。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class IotVideoDirectoryChannelRespDTO {

    private Long id;

    private String name;

    private Long deptId;

}
