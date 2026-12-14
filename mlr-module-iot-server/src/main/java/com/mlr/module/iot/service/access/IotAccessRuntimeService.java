package com.mlr.module.iot.service.access;

import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSnapshotDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeStatusDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSyncDTO;

/** 管理可信协议节点读取和确认接入配置的内部事务。 */
public interface IotAccessRuntimeService {

    /** 持有节点租约时返回所有发布快照，包含停用快照；其他实例得到空数据。 */
    IotAccessRuntimeSnapshotDTO synchronize(IotAccessRuntimeSyncDTO request);

    /** 仅回收请求实例仍持有的租约。 */
    boolean releaseLease(IotAccessRuntimeSyncDTO request);

    /** 目标版本仍匹配时写入节点实际应用结果。 */
    boolean report(IotAccessRuntimeStatusDTO report);

    /** 只续期现有租约，过期实例必须重新同步完整快照。 */
    boolean renewLease(IotAccessRuntimeSyncDTO request);
}
