package com.mlr.module.iot.dal.timeseries.postgresql;

import cn.hutool.core.date.LocalDateTimeUtil;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.json.JsonUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.device.vo.message.IotDeviceMessagePageReqVO;
import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyHistoryListReqVO;
import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyRespVO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceMessageDO;
import com.mlr.module.iot.dal.timeseries.IotDeviceMessageStore;
import com.mlr.module.iot.dal.timeseries.IotDevicePropertyStore;
import com.mlr.module.iot.dal.timeseries.postgresql.mapper.IotDeviceMessagePgMapper;
import com.mlr.module.iot.dal.timeseries.postgresql.mapper.IotDevicePropertyPgMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PostgreSQL 时序存储集成测试：真实 PG（可带 TimescaleDB）、真实 Mapper XML、分页插件
 *
 * 仅当设置以下环境变量时运行，否则整类跳过：
 * <ul>
 *     <li>IOT_TS_TEST_JDBC_URL：只允许 jdbc:postgresql://192.168.1.200:55432/iot_ts_test，
 *     可带 ?currentSchema=xxx 指定 schema</li>
 *     <li>IOT_TS_TEST_DB_USER / IOT_TS_TEST_DB_PASSWORD：账号口令，只从环境变量读取</li>
 *     <li>IOT_TS_TEST_TIMESCALEDB：设为 off 时以普通表方式建表并断言不是时序表；否则断言两张表都是时序表</li>
 * </ul>
 * 启动时执行模块的 sql/postgresql/20260928_init_iot_timeseries.sql，验证脚本可重复执行。
 * 每个用例在事务内执行并回滚，不留数据。
 */
@SpringJUnitConfig(PostgresTimeseriesStoreIntegrationTest.Config.class)
@EnabledIfEnvironmentVariable(named = "IOT_TS_TEST_JDBC_URL",
        matches = PostgresTimeseriesStoreIntegrationTest.ALLOWED_URL)
@Transactional
class PostgresTimeseriesStoreIntegrationTest {

    static final String ALLOWED_URL = "jdbc:postgresql://192\\.168\\.1\\.200:55432/iot_ts_test(?:\\?.*)?";

    private static final String DDL_PATH = "../sql/postgresql/20260928_init_iot_timeseries.sql";

    private static final long TENANT_A = 93001L;
    private static final long TENANT_B = 93002L;

    @Configuration
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = IotDeviceMessagePgMapper.class)
    static class Config {

        @Bean
        DataSource dataSource() throws Exception {
            String url = System.getenv("IOT_TS_TEST_JDBC_URL");
            if (url == null || !url.matches(ALLOWED_URL)) {
                throw new IllegalArgumentException("只允许 iot_ts_test 测试库");
            }
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.postgresql.Driver");
            ds.setUrl(url);
            ds.setUsername(System.getenv("IOT_TS_TEST_DB_USER"));
            ds.setPassword(System.getenv("IOT_TS_TEST_DB_PASSWORD"));
            applyDdl(ds);
            return ds;
        }

        private static void applyDdl(DataSource ds) throws Exception {
            String ddl = new String(Files.readAllBytes(resolveDdl()), StandardCharsets.UTF_8);
            if (isPlainMode()) {
                ddl = "SET mlr.iot_timescaledb = 'off';\n" + ddl;
            }
            try (Connection conn = ds.getConnection(); Statement statement = conn.createStatement()) {
                conn.setAutoCommit(true);
                statement.execute(ddl); // PgJDBC 支持一次执行多条语句（含 DO $$ 块）
            }
        }

        private static Path resolveDdl() {
            Path path = Paths.get(DDL_PATH);
            if (!Files.exists(path)) {
                path = Paths.get("mlr-backend/mlr-module-iot/sql/postgresql/20260928_init_iot_timeseries.sql");
            }
            return path;
        }

        @Bean
        SqlSessionFactory sqlSessionFactory(DataSource ds) throws Exception {
            MybatisSqlSessionFactoryBean bean = new MybatisSqlSessionFactoryBean();
            bean.setDataSource(ds);
            MybatisConfiguration configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            bean.setConfiguration(configuration);
            bean.setMapperLocations(new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:mapper/timeseries/*.xml"));
            MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
            interceptor.addInnerInterceptor(new PaginationInnerInterceptor()); // 与生产一致：不指定 DbType，自动识别
            bean.setPlugins(interceptor);
            return bean.getObject();
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource ds) {
            return new DataSourceTransactionManager(ds);
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource ds) {
            return new JdbcTemplate(ds);
        }

        @Bean
        IotDeviceMessageStore deviceMessageStore(IotDeviceMessagePgMapper mapper) {
            return new PostgresDeviceMessageStore(mapper);
        }

        @Bean
        IotDevicePropertyStore devicePropertyStore(IotDevicePropertyPgMapper mapper) {
            return new PostgresDevicePropertyStore(mapper);
        }

    }

    @Autowired
    private IotDeviceMessageStore messageStore;
    @Autowired
    private IotDevicePropertyStore propertyStore;
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * 本轮随机设备编号与时间窗（2099 年后的某个整点），避免与库里其它数据互相干扰
     */
    private final long deviceId = 9_000_000_000L + ThreadLocalRandom.current().nextLong(1_000_000_000L);
    private final long windowStart = LocalDateTimeUtil.toEpochMilli(LocalDateTime.of(2099, 1, 1, 0, 0)
            .plusHours(ThreadLocalRandom.current().nextInt(24 * 365 * 50)));

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    private static boolean isPlainMode() {
        return "off".equalsIgnoreCase(System.getenv("IOT_TS_TEST_TIMESCALEDB"));
    }

    // ========== 表结构 ==========

    @Test
    void tablesAreHypertablesUnlessPlainMode() {
        String schema = jdbc.queryForObject("SELECT current_schema()", String.class);
        Integer tables = jdbc.queryForObject("SELECT count(*) FROM pg_tables WHERE schemaname = ? "
                + "AND tablename IN ('iot_device_message', 'iot_device_property')", Integer.class, schema);
        assertEquals(2, tables);
        Integer hypertables = jdbc.queryForObject("SELECT count(*) FROM pg_extension WHERE extname = 'timescaledb'",
                Integer.class) == 0 ? 0 : jdbc.queryForObject("SELECT count(*) FROM timescaledb_information.hypertables "
                + "WHERE hypertable_schema = ? AND hypertable_name IN ('iot_device_message', 'iot_device_property')",
                Integer.class, schema);
        assertEquals(isPlainMode() ? 0 : 2, hypertables, "schema=" + schema);
    }

    // ========== 设备消息 ==========

    @Test
    void messageInsertAndPage_roundTripAndOrder() {
        insertMessage("m1", TENANT_A, windowStart + 1_001, true, false, "thing.property.post", "r1");
        insertMessage("m2", TENANT_A, windowStart + 2_002, false, false, "thing.service.invoke", "r2");
        insertMessage("m3", TENANT_A, windowStart + 3_003, true, true, "thing.service.invoke", "r2");

        // 分页：第 1 页 2 条，总数 3，按时间倒序
        PageResult<IotDeviceMessageDO> page = messageStore.selectPage(pageReq(1, 2));
        assertEquals(3L, page.getTotal());
        assertEquals(Arrays.asList("m3", "m2"), ids(page.getList()));
        assertEquals(Collections.singletonList("m1"), ids(messageStore.selectPage(pageReq(2, 2)).getList()));

        // 字段往返：毫秒时间、布尔、文本、整数
        IotDeviceMessageDO m3 = page.getList().get(0);
        assertEquals(windowStart + 3_003, m3.getTs());
        assertEquals(windowStart + 3_003 - 500, m3.getReportTime());
        assertEquals(deviceId, m3.getDeviceId());
        assertEquals(TENANT_A, m3.getTenantId());
        assertEquals("server-1", m3.getServerId());
        assertTrue(m3.getUpstream());
        assertTrue(m3.getReply());
        assertEquals("{\"temperature\":25.5}", m3.getParams());
        assertEquals("{\"ok\":true}", m3.getData());
        assertEquals(0, m3.getCode());
        assertEquals("成功", m3.getMsg());

        // 条件过滤
        IotDeviceMessagePageReqVO reqVO = pageReq(1, 10);
        reqVO.setMethod("thing.service.invoke");
        reqVO.setReply(false);
        assertEquals(Collections.singletonList("m2"), ids(messageStore.selectPage(reqVO).getList()));
        reqVO = pageReq(1, 10);
        reqVO.setUpstream(true);
        assertEquals(Arrays.asList("m3", "m1"), ids(messageStore.selectPage(reqVO).getList()));

        // 其它设备看不到
        IotDeviceMessagePageReqVO other = pageReq(1, 10);
        other.setDeviceId(deviceId + 1);
        assertEquals(0L, messageStore.selectPage(other).getTotal());
    }

    @Test
    void messageInsert_nullOptionalFields() {
        IotDeviceMessageDO message = IotDeviceMessageDO.builder().id("n1").deviceId(deviceId).tenantId(null)
                .ts(windowStart).reportTime(null).method("thing.state.update").build();
        messageStore.insert(message);
        IotDeviceMessageDO saved = messageStore.selectPage(pageReq(1, 10)).getList().get(0);
        assertEquals("n1", saved.getId());
        assertNull(saved.getReportTime());
        assertNull(saved.getParams());
        assertEquals(0L, saved.getTenantId());
    }

    @Test
    void messageSelectByRequestIdsAndReply() {
        insertMessage("req-1", TENANT_A, windowStart + 10, false, false, "thing.service.invoke", "r1");
        insertMessage("rep-1", TENANT_A, windowStart + 20, true, true, "thing.service.invoke", "r1");
        insertMessage("rep-2", TENANT_A, windowStart + 30, true, true, "thing.service.invoke", "r2");
        insertMessage("rep-9", TENANT_A, windowStart + 40, true, true, "thing.service.invoke", "r9");

        List<IotDeviceMessageDO> replies = messageStore.selectListByRequestIdsAndReply(deviceId,
                Arrays.asList("r1", "r2"), true);
        assertEquals(Arrays.asList("rep-2", "rep-1"), ids(replies));
        List<IotDeviceMessageDO> requests = messageStore.selectListByRequestIdsAndReply(deviceId,
                Collections.singletonList("r1"), false);
        assertEquals(Collections.singletonList("req-1"), ids(requests));
        assertTrue(messageStore.selectListByRequestIdsAndReply(deviceId + 1,
                Collections.singletonList("r1"), true).isEmpty());
    }

    @Test
    void messageCount_filtersByCurrentTenant() {
        seedStatistics();

        TenantContextHolder.setTenantId(TENANT_A);
        assertEquals(3L, messageStore.selectCountByCreateTime(windowStart));
        TenantContextHolder.setTenantId(TENANT_B);
        assertEquals(1L, messageStore.selectCountByCreateTime(windowStart));
        // 声明忽略租户：全租户口径
        TenantContextHolder.setIgnore(true);
        assertEquals(4L, messageStore.selectCountByCreateTime(windowStart));
        // 没有租户上下文：全租户口径
        TenantContextHolder.clear();
        assertEquals(4L, messageStore.selectCountByCreateTime(windowStart));
        // 起始时间过滤
        assertEquals(1L, messageStore.selectCountByCreateTime(windowStart + 3_600_000L));
        // 不传时间：统计全部（至少包含本轮 4 条）
        assertTrue(messageStore.selectCountByCreateTime(null) >= 4L);
    }

    @Test
    void messageCountGroupByHour_upDownAndTenant() {
        seedStatistics();
        long end = windowStart + 3 * 3_600_000L;

        TenantContextHolder.setTenantId(TENANT_A);
        List<Map<String, Object>> rows = messageStore.selectCountGroupByHour(windowStart, end);
        assertEquals(2, rows.size());
        // 第 0 小时：上行 2、下行 0；第 1 小时：上行 0、下行 1
        assertHour(rows.get(0), windowStart, 2, 0);
        assertHour(rows.get(1), windowStart + 3_600_000L, 0, 1);

        TenantContextHolder.clear();
        rows = messageStore.selectCountGroupByHour(windowStart, end);
        assertHour(rows.get(0), windowStart, 3, 0);
        assertHour(rows.get(1), windowStart + 3_600_000L, 0, 1);
    }

    // ========== 设备属性 ==========

    @Test
    void propertyValueTypesRoundTrip() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("IntValue", 25);                               // INT
        properties.put("FloatValue", 1.5F);                           // FLOAT
        properties.put("DoubleValue", 3.14159D);                      // DOUBLE
        properties.put("TextValue", "中文 abc");                       // TEXT
        properties.put("BoolValue", (byte) 1);                        // BOOL（物模型转换为 TINYINT）
        properties.put("EnumValue", (byte) 2);                        // ENUM
        properties.put("StructValue", "{\"Longitude\":116.4,\"Latitude\":39.9,\"on\":true}"); // STRUCT（已转 JSON 字符串）
        properties.put("DateValue", 1_727_500_000_123L);              // DATE（毫秒时间戳）
        properties.put("RawBool", Boolean.TRUE);                      // 原生布尔
        properties.put("RawMap", Collections.singletonMap("k", 1));   // 原生结构体
        long ts = windowStart + 123;
        propertyStore.insert(device(), properties, ts, ts - 7);

        assertEquals(25, history("IntValue").get(0).getValue());
        assertEquals(1.5D, history("FloatValue").get(0).getValue());
        assertEquals(3.14159D, history("DoubleValue").get(0).getValue());
        assertEquals("中文 abc", history("TextValue").get(0).getValue());
        assertEquals(1, history("BoolValue").get(0).getValue());
        assertEquals(2, history("EnumValue").get(0).getValue());
        assertEquals("{\"Longitude\":116.4,\"Latitude\":39.9,\"on\":true}", history("StructValue").get(0).getValue());
        assertEquals(1_727_500_000_123L, history("DateValue").get(0).getValue());
        assertEquals(Boolean.TRUE, history("RawBool").get(0).getValue());
        assertEquals(Collections.singletonMap("k", 1), history("RawMap").get(0).getValue());
        assertEquals(ts, history("IntValue").get(0).getUpdateTime());

        // 接口输出（JSON）与写入值一致：与 TDengine 版返回的 JSON 相同
        properties.forEach((identifier, value) -> assertEquals(JsonUtils.toJsonString(value),
                JsonUtils.toJsonString(history(identifier).get(0).getValue()), identifier));

        // 窄表：一行一个属性值；写入时带上产品与租户
        assertEquals(properties.size(), jdbc.queryForObject("SELECT count(*) FROM iot_device_property "
                + "WHERE device_id = ? AND product_id = 77 AND tenant_id = ?", Integer.class, deviceId, TENANT_A));
    }

    @Test
    void propertyHistory_timeRangeOrderAndOverwrite() {
        long t1 = windowStart + 1_000;
        long t2 = windowStart + 2_000;
        long t3 = windowStart + 3_000;
        propertyStore.insert(device(), Collections.singletonMap("Temperature", 10), t1, t1);
        propertyStore.insert(device(), Collections.singletonMap("Temperature", 20), t2, t2);
        propertyStore.insert(device(), Collections.singletonMap("Temperature", 30), t3, t3);
        propertyStore.insert(device(), Collections.singletonMap("Humidity", 60), t2, t2);
        // 同设备同属性同毫秒再次写入：覆盖（与 TDengine 同时间戳覆盖一致）
        propertyStore.insert(device(), Collections.singletonMap("Temperature", 21), t2, t2);

        List<IotDevicePropertyRespVO> all = history("Temperature");
        assertEquals(Arrays.asList(30, 21, 10), values(all));
        assertEquals(Arrays.asList(t3, t2, t1), updateTimes(all));

        IotDevicePropertyHistoryListReqVO reqVO = historyReq("Temperature");
        reqVO.setTimes(new LocalDateTime[]{LocalDateTimeUtil.of(t2), LocalDateTimeUtil.of(t3)});
        assertEquals(Arrays.asList(30, 21), values(propertyStore.selectListByHistory(reqVO)));

        assertEquals(Collections.singletonList(60), values(history("Humidity")));
        IotDevicePropertyHistoryListReqVO otherDevice = historyReq("Temperature");
        otherDevice.setDeviceId(deviceId + 1);
        assertTrue(propertyStore.selectListByHistory(otherDevice).isEmpty());
    }

    @Test
    void propertyDefine_isNoOp() {
        assertDoesNotThrow(() -> propertyStore.defineProductProperties(77L, Collections.emptyList()));
        assertDoesNotThrow(() -> messageStore.initialize());
    }

    // ========== 辅助方法 ==========

    /** 租户 A：第 0 小时 2 条上行、第 1 小时 1 条下行；租户 B：第 0 小时 1 条上行 */
    private void seedStatistics() {
        insertMessage("sa1", TENANT_A, windowStart + 60_000, true, false, "thing.property.post", "s1");
        insertMessage("sa2", TENANT_A, windowStart + 120_000, true, false, "thing.property.post", "s2");
        insertMessage("sa3", TENANT_A, windowStart + 3_600_000L + 5_000, false, false, "thing.service.invoke", "s3");
        insertMessage("sb1", TENANT_B, windowStart + 180_000, true, false, "thing.property.post", "s4");
    }

    private void insertMessage(String id, long tenantId, long ts, boolean upstream, boolean reply,
                               String method, String requestId) {
        messageStore.insert(IotDeviceMessageDO.builder()
                .id(id + "-" + deviceId).deviceId(deviceId).tenantId(tenantId).serverId("server-1")
                .upstream(upstream).reply(reply).identifier(null).requestId(requestId).method(method)
                .params("{\"temperature\":25.5}").data("{\"ok\":true}").code(0).msg("成功")
                .ts(ts).reportTime(ts - 500).build());
    }

    private List<String> ids(List<IotDeviceMessageDO> list) {
        List<String> result = new ArrayList<>();
        list.forEach(item -> result.add(item.getId().substring(0, item.getId().length() - ("-" + deviceId).length())));
        return result;
    }

    private IotDeviceMessagePageReqVO pageReq(int pageNo, int pageSize) {
        IotDeviceMessagePageReqVO reqVO = new IotDeviceMessagePageReqVO();
        reqVO.setDeviceId(deviceId);
        reqVO.setPageNo(pageNo);
        reqVO.setPageSize(pageSize);
        return reqVO;
    }

    private static void assertHour(Map<String, Object> row, long hourStart, int upstream, int downstream) {
        // 服务层按 (Timestamp) row.get("time") 读取，这里断言类型与取值
        assertInstanceOf(Timestamp.class, row.get("time"));
        assertEquals(hourStart, ((Timestamp) row.get("time")).getTime());
        assertEquals(upstream, ((Number) row.get("upstream_count")).intValue());
        assertEquals(downstream, ((Number) row.get("downstream_count")).intValue());
    }

    private IotDeviceDO device() {
        IotDeviceDO device = IotDeviceDO.builder().id(deviceId).productId(77L).build();
        device.setTenantId(TENANT_A);
        return device;
    }

    private IotDevicePropertyHistoryListReqVO historyReq(String identifier) {
        IotDevicePropertyHistoryListReqVO reqVO = new IotDevicePropertyHistoryListReqVO();
        reqVO.setDeviceId(deviceId);
        reqVO.setIdentifier(identifier);
        reqVO.setTimes(new LocalDateTime[]{LocalDateTimeUtil.of(windowStart),
                LocalDateTimeUtil.of(windowStart + 3_600_000L)});
        return reqVO;
    }

    private List<IotDevicePropertyRespVO> history(String identifier) {
        return propertyStore.selectListByHistory(historyReq(identifier));
    }

    private static List<Object> values(List<IotDevicePropertyRespVO> list) {
        List<Object> result = new ArrayList<>();
        list.forEach(item -> result.add(item.getValue()));
        return result;
    }

    private static List<Long> updateTimes(List<IotDevicePropertyRespVO> list) {
        List<Long> result = new ArrayList<>();
        list.forEach(item -> result.add(item.getUpdateTime()));
        return result;
    }

}
