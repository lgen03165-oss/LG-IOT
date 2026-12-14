package com.mlr.module.iot.api.video.dto;

/**
 * 通过 IoT 签发的围栏分析取流地址、画面版及通道当前归属，只在内网服务间传递。
 */
public record IotFenceVideoSourceRespDTO(String sourceUrl, String viewRevision, Long deptId) {

    /** 避免响应对象被记录时输出带有取流凭据的地址。 */
    @Override
    public String toString() {
        return "IotFenceVideoSourceRespDTO[viewRevision=" + viewRevision + ", deptId=" + deptId + "]";
    }
}
