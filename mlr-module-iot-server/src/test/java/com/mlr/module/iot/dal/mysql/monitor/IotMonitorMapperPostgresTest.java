package com.mlr.module.iot.dal.mysql.monitor;

import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 使用发布脚本验证属性入账、投递行映射和租约写回。每次执行独立 schema。 */
@EnabledIfEnvironmentVariable(named = "MLR_TEST_POSTGRES_URL", matches = "jdbc:postgresql:.+")
class IotMonitorMapperPostgresTest {

    @Test
    void capturesChangesAndFinishesOnlyTheCurrentClaim() throws Exception {
        var url = System.getenv("MLR_TEST_POSTGRES_URL");
        var user = System.getenv("MLR_TEST_POSTGRES_USER");
        var password = System.getenv("MLR_TEST_POSTGRES_PASSWORD");
        var schema = "iot_monitor_mapper_" + UUID.randomUUID().toString().replace("-", "");
        var admin = new UnpooledDataSource("org.postgresql.Driver", url, user, password);
        try (var connection = admin.getConnection(); var statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA " + schema);
            try {
                var isolatedUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema;
                var isolated = new UnpooledDataSource("org.postgresql.Driver", isolatedUrl, user, password);
                initialize(isolated);
                var configuration = new Configuration(new Environment("monitor",
                        new JdbcTransactionFactory(), isolated));
                configuration.setMapUnderscoreToCamelCase(true);
                configuration.addMapper(IotMonitorPropertyMapper.class);
                configuration.addMapper(IotMonitorNoticeDeliveryMapper.class);
                var sessions = new SqlSessionFactoryBuilder().build(configuration);
                try (var session = sessions.openSession()) {
                    var properties = session.getMapper(IotMonitorPropertyMapper.class);
                    var at = LocalDateTime.of(2026, 12, 3, 10, 0);
                    assertEquals(List.of(1), properties.lockWatchedProperties(7, 13, "{\"temperature\":10}"));
                    properties.capture(7, 13, "first", at, "{\"temperature\":10}", "{}");
                    properties.capture(7, 13, "second", at.plusMinutes(1), "{\"temperature\":11}", "{}");
                    session.commit();
                }
                try (var session = sessions.openSession(true)) {
                    var deliveries = session.getMapper(IotMonitorNoticeDeliveryMapper.class);
                    var claimed = deliveries.claim();
                    assertEquals(1, claimed.size());
                    var row = claimed.getFirst();
                    assertTrue(row.getEventId() > 0);
                    assertEquals(7, row.getTenantId());
                    assertEquals("DEVICE", row.getTargetType());
                    assertEquals(13, row.getTargetId());
                    assertEquals(29, row.getRecipientId());
                    assertEquals("APP", row.getChannel());
                    assertEquals(1, row.getAttempts());
                    assertTrue(row.getContent().contains("temperature"));
                    var target = deliveries.selectTarget(7, "DEVICE", 13);
                    assertEquals(17L, target.getDeptId());
                    assertEquals("23", target.getCreator());
                    assertEquals(1, deliveries.postpone(row));
                    row.setAttempts(0);
                    assertEquals(0, deliveries.finish(row, "SKIPPED"));
                    row.setAttempts(1);
                    assertEquals(1, deliveries.finish(row, "ACCEPTED"));
                    assertTrue(deliveries.claim().isEmpty());
                    try (var query = session.getConnection().createStatement();
                         var result = query.executeQuery("SELECT status FROM iot_monitor_notice_delivery")) {
                        assertTrue(result.next());
                        assertEquals("ACCEPTED", result.getString(1));
                    }
                }
            } finally {
                statement.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }

    private static void initialize(UnpooledDataSource source) throws Exception {
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE iot_device (id bigint, tenant_id bigint, dept_id bigint, creator varchar,
                        deleted smallint, nickname varchar, device_name varchar, state int);
                    CREATE TABLE iot_video_device (id bigint, tenant_id bigint, dept_id bigint, creator varchar,
                        deleted smallint, custom_name varchar, name varchar, online boolean);
                    CREATE TABLE iot_video_channel (LIKE iot_video_device);
                    INSERT INTO iot_device VALUES (13, 7, 17, '23', 0, '', '温度计', 1);
                    """);
            var scripts = Path.of("..", "sql", "postgresql");
            statement.execute(Files.readString(scripts.resolve("20261203_monitor_notice_config.sql")));
            statement.execute(Files.readString(scripts.resolve("20261203_monitor_notice_events.sql")));
            statement.execute("""
                    INSERT INTO iot_monitor_notice_config
                       (tenant_id, target_type, target_id, recipient_ids, data_channels, property_keys)
                    VALUES (7, 'DEVICE', 13, ARRAY[29], ARRAY['APP'], ARRAY['temperature'])
                    """);
        }
    }

}
