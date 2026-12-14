package com.mlr.module.iot.core.biz;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSnapshotDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeStatusDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSyncDTO;

/** 受信任协议节点读取接入快照、回报应用结果的内部接口。 */
public interface IotAccessRuntimeApi {

    /** 租约保留期，网关须在该期限前主动停止发送现场请求。 */
    long LEASE_MILLIS = 45_000;

    /** 网关本地采集期限，短于数据库租约以留出在途请求的安全余量。 */
    long LOCAL_LEASE_MILLIS = 35_000;

    /** 申请或续约并读取完整快照，返回空数据表示由其他实例持有。 */
    CommonResult<IotAccessRuntimeSnapshotDTO> synchronize(IotAccessRuntimeSyncDTO request);

    /** 实例排空所有监听后主动让出节点，避免正常部署等待租约过期。 */
    CommonResult<Boolean> releaseLease(IotAccessRuntimeSyncDTO request);

    /** 仅确认仍与目标发布版本匹配的状态。 */
    CommonResult<Boolean> report(IotAccessRuntimeStatusDTO status);

    /** 只续期现有租约，过期实例必须重新同步完整快照。 */
    CommonResult<Boolean> renewLease(IotAccessRuntimeSyncDTO request);
}
