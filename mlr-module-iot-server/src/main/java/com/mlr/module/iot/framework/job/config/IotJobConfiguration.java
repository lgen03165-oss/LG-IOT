package com.mlr.module.iot.framework.job.config;

import com.mlr.module.iot.framework.job.core.IotSchedulerManager;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;

/**
 * IoT 模块的 Job 自动配置类
 *
 * @author 芋道源码
 */
@Configuration
public class IotJobConfiguration {

    @Bean(initMethod = "start", destroyMethod = "stop")
    public IotSchedulerManager iotSchedulerManager(DataSource dataSource,
                                                   ApplicationContext applicationContext,
                                                   Environment environment) {
        // 数据库方言由框架 IdTypeEnvironmentPostProcessor 按主数据源类型写入（PostgreSQL 为 PostgreSQLDelegate）；
        // 本调度器自建 Quartz 配置，不读 spring.quartz.*，需显式带过来，否则 PG 下二进制列读写失败
        return new IotSchedulerManager(dataSource, applicationContext,
                environment.getProperty("mlr.quartz.jdbc.driver-delegate-class", "org.quartz.impl.jdbcjobstore.PostgreSQLDelegate"));
    }

}
