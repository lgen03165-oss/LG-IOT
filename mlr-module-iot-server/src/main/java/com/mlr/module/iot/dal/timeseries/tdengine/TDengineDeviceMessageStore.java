package com.mlr.module.iot.dal.timeseries.tdengine;

import cn.hutool.core.util.StrUtil;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.device.vo.message.IotDeviceMessagePageReqVO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceMessageDO;
import com.mlr.module.iot.dal.tdengine.IotDeviceMessageMapper;
import com.mlr.module.iot.dal.timeseries.IotDeviceMessageStore;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 设备消息的 TDengine 存储：包装原有 {@link IotDeviceMessageMapper}，行为与迁移前一致
 *
 * 超级表 device_message，每台设备一张子表 device_message_{deviceId}。
 * 统计类查询为全租户口径（Mapper 忽略租户拦截）。
 */
@Slf4j
@RequiredArgsConstructor
public class TDengineDeviceMessageStore implements IotDeviceMessageStore {

    private final IotDeviceMessageMapper deviceMessageMapper;

    @Override
    public void initialize() {
        if (StrUtil.isNotEmpty(deviceMessageMapper.showSTable())) {
            log.info("[initialize][设备消息超级表已存在，创建跳过]");
            return;
        }
        log.info("[initialize][设备消息超级表不存在，创建开始...]");
        deviceMessageMapper.createSTable();
        log.info("[initialize][设备消息超级表不存在，创建成功]");
    }

    @Override
    public void insert(IotDeviceMessageDO message) {
        deviceMessageMapper.insert(message);
    }

    @Override
    public PageResult<IotDeviceMessageDO> selectPage(IotDeviceMessagePageReqVO reqVO) {
        try {
            IPage<IotDeviceMessageDO> page = deviceMessageMapper.selectPage(
                    new Page<>(reqVO.getPageNo(), reqVO.getPageSize()), reqVO);
            return new PageResult<>(page.getRecords(), page.getTotal());
        } catch (Exception exception) {
            // 设备还没有任何消息时，子表不存在
            if (StrUtil.contains(exception.getMessage(), "Table does not exist")) {
                return PageResult.empty();
            }
            throw exception;
        }
    }

    @Override
    public List<IotDeviceMessageDO> selectListByRequestIdsAndReply(Long deviceId, Collection<String> requestIds,
                                                                   Boolean reply) {
        return deviceMessageMapper.selectListByRequestIdsAndReply(deviceId, requestIds, reply);
    }

    @Override
    public Long selectCountByCreateTime(Long createTime) {
        return deviceMessageMapper.selectCountByCreateTime(createTime);
    }

    @Override
    public List<Map<String, Object>> selectCountGroupByHour(Long startTime, Long endTime) {
        return deviceMessageMapper.selectDeviceMessageCountGroupByDate(startTime, endTime);
    }

}
