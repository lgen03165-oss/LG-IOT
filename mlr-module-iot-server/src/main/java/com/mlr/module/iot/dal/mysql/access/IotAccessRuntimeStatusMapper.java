package com.mlr.module.iot.dal.mysql.access;

import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.module.iot.dal.dataobject.access.IotAccessRuntimeStatusDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

/** 运行状态按网关编号幂等覆盖，由已认证的服务节点写入。 */
@Mapper
public interface IotAccessRuntimeStatusMapper extends BaseMapperX<IotAccessRuntimeStatusDO> {

    /** 目标快照在网关行锁下已核对，重复心跳不会生成额外的运行状态行。 */
    @Insert("""
            INSERT INTO iot_access_runtime_status
                (gateway_id, release_id, applied_release_id, node_code, instance_id, status, error, active_connections, device_stats,
                 tenant_id, dept_id, creator, updater, create_time, update_time, deleted)
            VALUES
                (#{gatewayId}, #{releaseId}, #{appliedReleaseId}, #{nodeCode}, #{instanceId}, #{status}, #{error},
                 #{activeConnections}, #{deviceStats}, #{tenantId}, #{deptId}, 'iot-gateway', 'iot-gateway',
                 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
            ON CONFLICT (gateway_id) DO UPDATE SET
                release_id = EXCLUDED.release_id,
                applied_release_id = EXCLUDED.applied_release_id,
                node_code = EXCLUDED.node_code,
                instance_id = EXCLUDED.instance_id,
                status = EXCLUDED.status,
                error = EXCLUDED.error,
                active_connections = EXCLUDED.active_connections,
                device_stats = EXCLUDED.device_stats,
                updater = EXCLUDED.updater,
                update_time = EXCLUDED.update_time
            """)
    int upsert(IotAccessRuntimeStatusDO status);
}
