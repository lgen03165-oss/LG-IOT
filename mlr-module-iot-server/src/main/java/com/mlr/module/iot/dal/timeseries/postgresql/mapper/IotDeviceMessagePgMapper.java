package com.mlr.module.iot.dal.timeseries.postgresql.mapper;

import com.mlr.module.iot.core.biz.dto.IotAccessDeviceStatsDTO;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.mlr.module.iot.controller.admin.device.vo.message.IotDeviceMessagePageReqVO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceMessageDO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 设备消息 PostgreSQL Mapper，表 iot_device_message，走主数据源
 *
 * 不加 {@code @Mapper}：只在 postgresql 模式下由
 * {@link com.mlr.module.iot.framework.timeseries.config.IotTimeseriesConfiguration} 扫描注册。
 * 租户条件由 SQL 显式传入（tenantId 为空表示不过滤），因此关闭租户拦截，避免重复拼接。
 */
@InterceptorIgnore(tenantLine = "true")
public interface IotDeviceMessagePgMapper {

    void insert(IotDeviceMessageDO message);

    IPage<IotDeviceMessageDO> selectPage(IPage<IotDeviceMessageDO> page,
                                         @Param("reqVO") IotDeviceMessagePageReqVO reqVO);

    List<IotDeviceMessageDO> selectListByRequestIdsAndReply(@Param("deviceId") Long deviceId,
                                                            @Param("requestIds") Collection<String> requestIds,
                                                            @Param("reply") Boolean reply);

    Long selectCountByCreateTime(@Param("createTime") Long createTime,
                                 @Param("tenantId") Long tenantId);

    List<Map<String, Object>> selectCountGroupByHour(@Param("startTime") Long startTime,
                                                     @Param("endTime") Long endTime,
                                                     @Param("tenantId") Long tenantId);

    /** 已按企业和岗位过滤设备。按租户、设备取最近一条属性上报，避免逐设备往返数据库。 */
    @Select("""
            <script>
            SELECT wanted.id AS device_id, (EXTRACT(EPOCH FROM last_message.ts) * 1000)::bigint AS ts
              FROM (VALUES
                <foreach collection="ids" item="id" separator=",">(CAST(#{id} AS bigint))</foreach>
              ) AS wanted(id)
              CROSS JOIN LATERAL (
                SELECT ts FROM iot_device_message
                 WHERE device_id = wanted.id AND tenant_id = #{tenantId}
                   AND upstream IS TRUE AND method = #{method}
                 ORDER BY ts DESC LIMIT 1
              ) AS last_message
            </script>
            """)
    List<IotDeviceMessageDO> selectLastPropertyTimes(@Param("tenantId") Long tenantId,
                                                     @Param("ids") Collection<Long> ids,
                                                     @Param("method") String method);

    /** 已过滤的设备最近 32 轮中实际入库的属性上报数。重复投递按设备和请求编号去重。 */
    @Select("""
            <script>
            <foreach collection="samples" item="sample" separator=" UNION ALL ">
                SELECT CAST(#{sample.deviceId} AS bigint) AS device_id,
                       COUNT(DISTINCT request_id)::integer AS stored_polls
                  FROM iot_device_message
                 WHERE tenant_id = #{tenantId} AND device_id = #{sample.deviceId}
                   AND upstream IS TRUE AND method = #{method} AND request_id IN
                   <foreach collection="sample.recentPollIds" item="request" open="(" close=")" separator=",">
                       #{request}
                   </foreach>
            </foreach>
            </script>
            """)
    List<IotAccessDeviceStatsDTO> countStoredPolls(@Param("tenantId") Long tenantId,
                                                   @Param("samples") List<IotAccessDeviceStatsDTO> samples,
                                                   @Param("method") String method);
}
