package com.mlr.module.iot.dal.mysql.notice;

import com.mlr.framework.common.util.json.JsonUtils;
import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticeRespVO;
import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticeSaveReqVO;
import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;
import jakarta.annotation.Resource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 访问复合主键的监管配置；每个查询包含来自服务端上下文的租户条件。 */
@Repository
public class MonitorNoticeConfigMapper {
    @Resource
    private NamedParameterJdbcTemplate jdbc;

    /** 经对象服务验证可见性后取得当前部门和创建人，与投递时采用同一数据范围。 */
    public Map<String, Object> getOwnership(long tenant, MonitorNoticeTarget type, long id) {
        return jdbc.queryForMap("SELECT dept_id, creator FROM " + type.getTable()
                + " WHERE tenant_id=:tenant AND id=:id AND deleted=0",
                Map.of("tenant", tenant, "id", id));
    }

    /** 读取完整渠道和接收人；无配置时返回关闭状态。 */
    public MonitorNoticeRespVO get(long tenant, MonitorNoticeTarget type, long id) {
        MonitorNoticeRespVO result = new MonitorNoticeRespVO();
        result.setTargetType(type);
        result.setTargetId(id);
        result.setRecipientIds(List.of());
        result.setOnlineChannels(List.of());
        result.setOfflineChannels(List.of());
        result.setDataChannels(List.of());
        result.setPropertyKeys(List.of());
        jdbc.query("""
                SELECT recipient_ids, online_channels, offline_channels, data_channels, property_keys
                FROM iot_monitor_notice_config WHERE tenant_id=:tenant AND target_type=:type AND target_id=:id
                """, Map.of("tenant", tenant, "type", type.name(), "id", id), (ResultSet rows) -> {
            if (rows.next()) {
                result.setRecipientIds(Arrays.asList((Long[]) rows.getArray("recipient_ids").getArray()));
                result.setOnlineChannels(strings(rows, "online_channels"));
                result.setOfflineChannels(strings(rows, "offline_channels"));
                result.setDataChannels(strings(rows, "data_channels"));
                result.setPropertyKeys(strings(rows, "property_keys"));
            }
            return result;
        });
        return result;
    }

    private List<String> strings(ResultSet row, String column) throws SQLException {
        return Arrays.asList((String[]) row.getArray(column).getArray());
    }

    /** 与唯一主键冲突时替换整套设置，并发保存不会留下多份配置。 */
    public void save(long tenant, MonitorNoticeSaveReqVO config) {
        var args = new MapSqlParameterSource("tenant", tenant).addValue("type", config.getTargetType().name())
                .addValue("id", config.getTargetId());
        if (config.getOnlineChannels().isEmpty() && config.getOfflineChannels().isEmpty()
                && config.getDataChannels().isEmpty()) {
            jdbc.update("DELETE FROM iot_monitor_notice_config WHERE tenant_id=:tenant AND target_type=:type AND target_id=:id", args);
            return;
        }
        args.addValue("users", JsonUtils.toJsonString(config.getRecipientIds()))
                .addValue("online", JsonUtils.toJsonString(config.getOnlineChannels()))
                .addValue("offline", JsonUtils.toJsonString(config.getOfflineChannels()))
                .addValue("data", JsonUtils.toJsonString(config.getDataChannels()))
                .addValue("keys", JsonUtils.toJsonString(config.getPropertyKeys()));
        jdbc.update("""
                INSERT INTO iot_monitor_notice_config
                    (tenant_id,target_type,target_id,recipient_ids,online_channels,offline_channels,data_channels,property_keys)
                VALUES (:tenant,:type,:id,ARRAY(SELECT jsonb_array_elements_text(CAST(:users AS jsonb))::bigint),
                    ARRAY(SELECT jsonb_array_elements_text(CAST(:online AS jsonb))),
                    ARRAY(SELECT jsonb_array_elements_text(CAST(:offline AS jsonb))),
                    ARRAY(SELECT jsonb_array_elements_text(CAST(:data AS jsonb))),
                    ARRAY(SELECT jsonb_array_elements_text(CAST(:keys AS jsonb))))
                ON CONFLICT (tenant_id,target_type,target_id) DO UPDATE SET recipient_ids=excluded.recipient_ids,
                    online_channels=excluded.online_channels,offline_channels=excluded.offline_channels,
                    data_channels=excluded.data_channels,property_keys=excluded.property_keys
                """, args);
    }

    /** 只读取当前可见分页中对象的启用类型，列表不会带出接收人。 */
    public Map<Long, List<String>> getTypes(long tenant, MonitorNoticeTarget target, Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<String>> result = new HashMap<>();
        jdbc.query("""
                SELECT target_id, array_remove(ARRAY[
                    CASE WHEN cardinality(online_channels)>0 THEN 'ONLINE' END,
                    CASE WHEN cardinality(offline_channels)>0 THEN 'OFFLINE' END,
                    CASE WHEN cardinality(data_channels)>0 THEN 'DATA' END], NULL) AS types
                FROM iot_monitor_notice_config WHERE tenant_id=:tenant AND target_type=:type AND target_id IN (:ids)
                """, Map.of("tenant", tenant, "type", target.name(), "ids", ids), (ResultSet rows) -> {
            while (rows.next()) {
                result.put(rows.getLong("target_id"), strings(rows, "types"));
            }
            return result;
        });
        return result;
    }
}
