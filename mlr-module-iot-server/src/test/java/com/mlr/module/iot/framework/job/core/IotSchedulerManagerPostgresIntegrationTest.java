package com.mlr.module.iot.framework.job.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 PostgreSQL 上的 Quartz 集群存储回归：物联网默认的 PostgreSQL 方言类必须真的传进自建调度器。
 *
 * <p>Quartz 把 JobDataMap 序列化进二进制列；PostgreSQL 的 bytea 只有 PostgreSQLDelegate 能正确读回，
 * 默认的 StdJDBCDelegate 读取时报错。所以「存一个带数据的任务、再从库里读回来」能直接证明方言类生效，
 * 对照组用默认方言类证明这个断言不是空转。
 *
 * <p>仅在提供专用测试库时运行：IOT_QUARTZ_PG_TEST_URL（库名须为 iot_app_test，且已执行
 * sql/postgresql/iot/20260928_init_iot_quartz.sql）、IOT_QUARTZ_PG_TEST_USER、IOT_QUARTZ_PG_TEST_PASSWORD。
 */
@EnabledIfEnvironmentVariable(named = "IOT_QUARTZ_PG_TEST_URL",
        matches = "jdbc:postgresql://[0-9.]+:[0-9]+/iot_app_test(?:\\?.*)?")
class IotSchedulerManagerPostgresIntegrationTest {

    private IotSchedulerManager manager;
    private GenericApplicationContext context;
    private String jobName;

    public static class NoopJob implements Job {
        @Override
        public void execute(JobExecutionContext context) {
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        if (manager != null) {
            try {
                if (jobName != null) manager.deleteJob(jobName);
            } finally {
                manager.stop();
                context.close();
            }
        }
    }

    @Test
    void jobDataRoundTripsThroughByteaWithPostgresDelegate() throws Exception {
        String url = System.getenv("IOT_QUARTZ_PG_TEST_URL");
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.datasource.dynamic.datasource.master.url", url);
        String delegate = environment.getProperty("mlr.quartz.jdbc.driver-delegate-class", "org.quartz.impl.jdbcjobstore.PostgreSQLDelegate");
        assertEquals("org.quartz.impl.jdbcjobstore.PostgreSQLDelegate", delegate);

        Scheduler scheduler = start(delegate);
        assertEquals("规则-42", scheduler.getJobDetail(new JobKey(jobName)).getJobDataMap().get("ruleName"));
    }

    @Test
    void defaultDelegateCannotReadJobDataOnPostgres() throws Exception {
        // 对照组：不传方言类（即修正前自建调度器的状态），同样的读回在 PG 上失败
        Exception ex = assertThrows(Exception.class, () -> start(null).getJobDetail(new JobKey(jobName)).getJobDataMap());
        // 只接受「按 long 读 bytea」这一种失败，排除连不上库等无关原因造成的假通过
        assertTrue(String.valueOf(ex.getMessage()).contains("Bad value for type long"), ex::toString);
    }

    private Scheduler start(String delegate) throws Exception {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                System.getenv("IOT_QUARTZ_PG_TEST_URL"),
                System.getenv("IOT_QUARTZ_PG_TEST_USER"),
                System.getenv("IOT_QUARTZ_PG_TEST_PASSWORD"));
        dataSource.setDriverClassName("org.postgresql.Driver");
        context = new GenericApplicationContext();
        context.refresh();
        manager = new IotSchedulerManager(dataSource, context, delegate);
        manager.start();
        jobName = "pg-delegate-check-" + UUID.randomUUID();
        manager.addJob(NoopJob.class, jobName, "0 0 3 1 1 ? 2099", Map.of("ruleName", "规则-42"));
        return (Scheduler) ReflectionTestUtils.getField(manager, "scheduler");
    }

}
