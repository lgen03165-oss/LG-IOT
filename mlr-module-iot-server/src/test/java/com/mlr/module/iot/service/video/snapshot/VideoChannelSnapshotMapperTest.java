package com.mlr.module.iot.service.video.snapshot;

import static org.junit.jupiter.api.Assertions.*;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 沿原框架非删除值及实际Mapper绑定，防止封面操作改变设备或错用布尔SQL。 */
class VideoChannelSnapshotMapperTest {
    @Test
    void snapshotUpdateKeepsDeviceBindingAndUsesNativeLogicalDeleteValue() {
        var configuration = new MybatisConfiguration();
        configuration.addMapper(VideoChannelMapper.class);
        var statement = configuration.getMappedStatement(VideoChannelMapper.class.getName() + ".updateSnapshot");
        var time = LocalDateTime.of(2026, 11, 4, 18, 0);
        var bound = statement.getBoundSql(Map.of("id", 3L, "tenantId", 124L,
                "url", "mlr-infra:00000000-0000-4000-8000-000000000001", "time", time, "updater", "260"));
        String sql = bound.getSql().replaceAll("\\s+", " ").trim();
        String notDeleted = GlobalConfigUtils.getGlobalConfig(configuration).getDbConfig().getLogicNotDeleteValue();
        assertTrue(sql.endsWith("AND deleted = " + notDeleted));
        assertFalse(sql.substring(0, sql.indexOf(" WHERE ")).contains("device_id"));
        assertFalse(sql.substring(0, sql.indexOf(" WHERE ")).contains("source_type"));
        assertEquals(java.util.List.of("url", "time", "time", "updater", "id", "tenantId"),
                bound.getParameterMappings().stream().map(org.apache.ibatis.mapping.ParameterMapping::getProperty).toList());
    }
}
