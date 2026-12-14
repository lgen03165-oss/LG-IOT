package com.mlr.module.iot.dal.mysql.monitor;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/** 属性上报过程使用的监听配置与事件写入，设备及租户来自已核验的上报上下文。 */
@Mapper
@InterceptorIgnore(tenantLine = "true", dataPermission = "true")
public interface IotMonitorPropertyMapper {

    /** 锁定对应设备的监听配置，使并发上报在同一事务中按提交顺序比较属性。 */
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            SELECT 1 FROM iot_monitor_notice_config WHERE tenant_id=#{tenantId} AND target_type='DEVICE'
               AND target_id=#{deviceId} AND cardinality(data_channels)>0
               AND jsonb_exists_any(CAST(#{incoming} AS jsonb), property_keys)
            FOR UPDATE
            """)
    List<Integer> lockWatchedProperties(@Param("tenantId") long tenantId, @Param("deviceId") long deviceId,
                                        @Param("incoming") String incoming);

    /** 在同一写事务中比较属性并记录变化事件及待投递项，旧上报和重复上报由数据库忽略。 */
    @Select(value = """
            SELECT CAST(iot_monitor_capture_properties(#{tenantId}, #{deviceId}, #{messageId},
                CAST(#{reportTime} AS timestamp), CAST(#{incoming} AS jsonb), CAST(#{cached} AS jsonb)) AS text)
            """, affectData = true)
    String capture(@Param("tenantId") long tenantId, @Param("deviceId") long deviceId,
                   @Param("messageId") String messageId, @Param("reportTime") LocalDateTime reportTime,
                   @Param("incoming") String incoming, @Param("cached") String cached);

}
