package com.mlr.module.iot.dal.mysql.access;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;

/** 由数据库在不同接入网关间保证每个设备只有一个采集归属。 */
@Mapper
public interface IotAccessDeviceClaimMapper {

    /** 占用已有设备编号。同一租户、同一网关可以重复保存，其他网关返回零行。 */
    @Insert("""
            INSERT INTO iot_access_device_claim (device_id, tenant_id, gateway_id)
            VALUES (#{deviceId}, #{tenantId}, #{gatewayId})
            ON CONFLICT (device_id) DO UPDATE SET gateway_id = EXCLUDED.gateway_id
            WHERE iot_access_device_claim.tenant_id = EXCLUDED.tenant_id
              AND iot_access_device_claim.gateway_id = EXCLUDED.gateway_id
            """)
    int reserve(@Param("deviceId") Long deviceId, @Param("tenantId") Long tenantId,
                @Param("gatewayId") Long gatewayId);

    /** 只在节点确认新快照生效后释放旧设备，避免旧节点仍在轮询时被新网关接管。 */
    @Delete("""
            <script>
            DELETE FROM iot_access_device_claim WHERE tenant_id = #{tenantId} AND gateway_id = #{gatewayId}
            <if test="retained != null and !retained.isEmpty()">
                AND device_id NOT IN
                <foreach collection="retained" item="deviceId" open="(" separator="," close=")">
                    #{deviceId}
                </foreach>
            </if>
            </script>
            """)
    int releaseExcept(@Param("tenantId") Long tenantId, @Param("gatewayId") Long gatewayId,
                      @Param("retained") Collection<Long> retained);
}
