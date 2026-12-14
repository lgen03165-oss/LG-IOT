package com.mlr.module.iot.framework.timeseries.config;

import com.mlr.module.iot.dal.tdengine.IotDeviceMessageMapper;
import com.mlr.module.iot.dal.tdengine.IotDevicePropertyMapper;
import com.mlr.module.iot.dal.timeseries.IotDeviceMessageStore;
import com.mlr.module.iot.dal.timeseries.IotDevicePropertyStore;
import com.mlr.module.iot.dal.timeseries.postgresql.PostgresDeviceMessageStore;
import com.mlr.module.iot.dal.timeseries.postgresql.PostgresDevicePropertyStore;
import com.mlr.module.iot.dal.timeseries.postgresql.mapper.IotDeviceMessagePgMapper;
import com.mlr.module.iot.dal.timeseries.postgresql.mapper.IotDevicePropertyPgMapper;
import com.mlr.module.iot.dal.timeseries.tdengine.TDengineDeviceMessageStore;
import com.mlr.module.iot.dal.timeseries.tdengine.TDengineDevicePropertyStore;
import com.mlr.module.iot.framework.tdengine.config.TDengineTableInitRunner;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * {@link IotTimeseriesConfiguration} 的装配测试：按 mlr.iot.timeseries.type 只装配一侧实现
 *
 * 上下文里只有一个不可连接的 mock 数据源（相当于只有主库），用来证明 PostgreSQL 模式
 * 不需要 tdengine 数据源、也不会产生任何 TDengine Bean。
 */
class IotTimeseriesConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(MybatisOnlyConfig.class, IotTimeseriesConfiguration.class);

    @Test
    void postgresqlIsDefault_andNoTDengineBeans() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(IotDeviceMessageStore.class)).isInstanceOf(PostgresDeviceMessageStore.class);
            assertThat(context.getBean(IotDevicePropertyStore.class)).isInstanceOf(PostgresDevicePropertyStore.class);
            assertThat(context).hasSingleBean(IotDeviceMessagePgMapper.class);
            assertThat(context).hasSingleBean(IotDevicePropertyPgMapper.class);
            assertThat(context).doesNotHaveBean(IotDeviceMessageMapper.class);
            assertThat(context).doesNotHaveBean(IotDevicePropertyMapper.class);
            assertThat(context).doesNotHaveBean(TDengineTableInitRunner.class);
            assertThat(Arrays.stream(context.getBeanDefinitionNames()))
                    .noneMatch(name -> name.toLowerCase().contains("tdengine"));
        });
    }

    @Test
    void postgresqlExplicit_caseInsensitive() {
        runner.withPropertyValues("mlr.iot.timeseries.type=PostgreSQL").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(IotDeviceMessageStore.class)).isInstanceOf(PostgresDeviceMessageStore.class);
            assertThat(context).doesNotHaveBean(TDengineTableInitRunner.class);
        });
    }

    @Test
    void tdengineMode_wiresTDengineImplementations() {
        runner.withPropertyValues("mlr.iot.timeseries.type=tdengine").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(IotDeviceMessageStore.class)).isInstanceOf(TDengineDeviceMessageStore.class);
            assertThat(context.getBean(IotDevicePropertyStore.class)).isInstanceOf(TDengineDevicePropertyStore.class);
            assertThat(context).hasSingleBean(IotDeviceMessageMapper.class);
            assertThat(context).hasSingleBean(IotDevicePropertyMapper.class);
            assertThat(context).hasSingleBean(TDengineTableInitRunner.class);
            assertThat(context).doesNotHaveBean(IotDeviceMessagePgMapper.class);
            assertThat(context).doesNotHaveBean(IotDevicePropertyPgMapper.class);
        });
    }

    @Test
    void unsupportedType_failFast() {
        runner.withPropertyValues("mlr.iot.timeseries.type=mysql").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("mlr.iot.timeseries.type");
        });
    }

    @Test
    void timeseriesMappers_mustNotCarryMapperAnnotation() {
        // 全局 @MapperScan(annotationClass = Mapper.class) 会扫描整个 iot 包；带上 @Mapper 的一侧会在两种模式下都被注册，
        // PostgreSQL 模式就会出现走 tdengine 数据源的 Bean。本类的上下文不含全局扫描，所以单独守住这一点
        Arrays.asList(IotDeviceMessageMapper.class, IotDevicePropertyMapper.class,
                        IotDeviceMessagePgMapper.class, IotDevicePropertyPgMapper.class)
                .forEach(mapper -> assertThat(mapper.isAnnotationPresent(Mapper.class))
                        .as(mapper.getSimpleName()).isFalse());
    }

    @Configuration(proxyBeanMethods = false)
    static class MybatisOnlyConfig {

        @Bean
        DataSource dataSource() {
            return mock(DataSource.class);
        }

        @Bean
        SqlSessionFactory sqlSessionFactory(DataSource dataSource) throws Exception {
            MybatisSqlSessionFactoryBean bean = new MybatisSqlSessionFactoryBean();
            bean.setDataSource(dataSource);
            bean.setConfiguration(new MybatisConfiguration());
            return bean.getObject();
        }

    }

}
