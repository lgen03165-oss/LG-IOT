package com.mlr.module.iot.dal.timeseries.postgresql;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.device.vo.message.IotDeviceMessagePageReqVO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceMessageDO;
import com.mlr.module.iot.dal.timeseries.IotDeviceMessageStore;
import com.mlr.module.iot.dal.timeseries.postgresql.mapper.IotDeviceMessagePgMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 设备消息的 PostgreSQL 存储（表 iot_device_message，可为 TimescaleDB 时序表），走主数据源
 *
 * 与 TDengine 版的刻意差异：统计类查询（计数、按小时统计）在有租户上下文时只统计当前租户；
 * TDengine 版为全租户口径。
 */
@Slf4j
@RequiredArgsConstructor
public class PostgresDeviceMessageStore implements IotDeviceMessageStore {

    private final IotDeviceMessagePgMapper deviceMessageMapper;

    @Override
    public void initialize() {
        // 表结构由 sql/postgresql/iot/20260928_init_iot_timeseries.sql 创建，启动时不做 DDL
        log.debug("[initialize][PostgreSQL 设备消息表由 SQL 脚本创建，跳过]");
    }

    @Override
    public void insert(IotDeviceMessageDO message) {
        deviceMessageMapper.insert(message);
    }

    @Override
    public PageResult<IotDeviceMessageDO> selectPage(IotDeviceMessagePageReqVO reqVO) {
        IPage<IotDeviceMessageDO> page = deviceMessageMapper.selectPage(
                new Page<>(reqVO.getPageNo(), reqVO.getPageSize()), reqVO);
        return new PageResult<>(page.getRecords(), page.getTotal());
    }

    @Override
    public List<IotDeviceMessageDO> selectListByRequestIdsAndReply(Long deviceId, Collection<String> requestIds,
                                                                   Boolean reply) {
        return deviceMessageMapper.selectListByRequestIdsAndReply(deviceId, requestIds, reply);
    }

    @Override
    public Long selectCountByCreateTime(Long createTime) {
        return deviceMessageMapper.selectCountByCreateTime(createTime, getStatisticsTenantId());
    }

    @Override
    public List<Map<String, Object>> selectCountGroupByHour(Long startTime, Long endTime) {
        return deviceMessageMapper.selectCountGroupByHour(startTime, endTime, getStatisticsTenantId());
    }

    /**
     * 统计口径的租户：有租户上下文且未声明忽略租户时，按当前租户过滤；否则统计全部
     */
    static Long getStatisticsTenantId() {
        if (TenantContextHolder.isIgnore()) {
            return null;
        }
        return TenantContextHolder.getTenantId();
    }

}
