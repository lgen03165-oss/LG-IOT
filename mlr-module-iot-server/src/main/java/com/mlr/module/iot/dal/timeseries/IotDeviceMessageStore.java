package com.mlr.module.iot.dal.timeseries;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.device.vo.message.IotDeviceMessagePageReqVO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceMessageDO;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 设备消息的时序存储
 *
 * 由配置 {@code mlr.iot.timeseries.type} 选择实现：postgresql（默认）或 tdengine，
 * 见 {@link com.mlr.module.iot.framework.timeseries.config.IotTimeseriesConfiguration}。
 * 调用方只依赖本接口，换存储只改配置。
 *
 * 时间参数与返回值统一为毫秒时间戳。
 */
public interface IotDeviceMessageStore {

    /**
     * 初始化存储结构（如 TDengine 超级表）。PostgreSQL 表由 SQL 脚本创建，此处为空操作。
     */
    void initialize();

    /**
     * 写入一条设备消息。params、data 需已序列化为 JSON 字符串。
     */
    void insert(IotDeviceMessageDO message);

    /**
     * 按设备分页查询消息，按存储时间倒序。设备归属由调用方先行校验。
     */
    PageResult<IotDeviceMessageDO> selectPage(IotDeviceMessagePageReqVO reqVO);

    /**
     * 按请求编号批量查询某设备的消息
     *
     * @param deviceId   设备编号
     * @param requestIds 请求编号集合，不能为空
     * @param reply      是否回复消息
     */
    List<IotDeviceMessageDO> selectListByRequestIdsAndReply(Long deviceId, Collection<String> requestIds,
                                                            Boolean reply);

    /**
     * 统计消息数量
     *
     * @param createTime 起始存储时间（毫秒），为空时统计全部
     */
    Long selectCountByCreateTime(Long createTime);

    /**
     * 按小时统计上下行消息数量
     *
     * @return 每小时一行：time（{@link java.sql.Timestamp}，整点）、upstream_count、downstream_count
     */
    List<Map<String, Object>> selectCountGroupByHour(Long startTime, Long endTime);

}
