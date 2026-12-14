package com.mlr.module.iot.framework.timeseries.config;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import cn.hutool.core.util.StrUtil;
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
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * IoT 时序数据（设备消息、设备属性历史）存储的装配
 *
 * 配置项 {@code mlr.iot.timeseries.type}：
 * <ul>
 *     <li>postgresql（默认）：写主数据源的 iot_device_message / iot_device_property 表，
 *     不需要 tdengine 数据源，也不会在启动时执行 DDL</li>
 *     <li>tdengine：写 dynamic-datasource 中名为 tdengine 的数据源，启动时初始化超级表，失败即退出</li>
 * </ul>
 *
 * 两种模式的 Mapper 都不加 {@code @Mapper}，只由本类按模式扫描注册，保证未选中的一侧不产生任何 Bean。
 * 注意：这里只用 {@link ConditionalOnProperty}，不要在被组件扫描的类上用 {@code @ConditionalOnBean}。
 */
@Configuration(proxyBeanMethods = false)
public class IotTimeseriesConfiguration {

    public static final String PROPERTY_PREFIX = ErrorCodeConstants.IOT_TIMESERIES_CONFIGURATION_PROPERTY_PREFIX_MESSAGE;
    public static final String PROPERTY_TYPE = ErrorCodeConstants.formatIotTimeseriesConfigurationPropertyTypeMessage(String.valueOf((Object) (PROPERTY_PREFIX)));

    public static final String TYPE_POSTGRESQL = ErrorCodeConstants.IOT_TIMESERIES_CONFIGURATION_TYPE_POSTGRESQL_MESSAGE;
    public static final String TYPE_TDENGINE = ErrorCodeConstants.IOT_TIMESERIES_CONFIGURATION_TYPE_TDENGINE_MESSAGE;

    public IotTimeseriesConfiguration(Environment environment) {
        String type = environment.getProperty(PROPERTY_TYPE, TYPE_POSTGRESQL);
        if (!StrUtil.equalsAnyIgnoreCase(type, TYPE_POSTGRESQL, TYPE_TDENGINE)) {
            throw new IllegalStateException(StrUtil.format(ErrorCodeConstants.IOT_TIMESERIES_CONFIGURATION_IOT_TIMESERIES_CONFIGURATION_MESSAGE,
                    PROPERTY_TYPE, type, TYPE_POSTGRESQL, TYPE_TDENGINE));
        }
    }

    /**
     * PostgreSQL 时序存储（默认）
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = PROPERTY_PREFIX, name = "type", havingValue = TYPE_POSTGRESQL, matchIfMissing = true)
    @MapperScan(basePackageClasses = IotDeviceMessagePgMapper.class,
            lazyInitialization = "${mybatis.lazy-initialization:false}")
    public static class PostgresqlTimeseriesConfiguration {

        @Bean
        public IotDeviceMessageStore iotDeviceMessageStore(IotDeviceMessagePgMapper deviceMessageMapper) {
            return new PostgresDeviceMessageStore(deviceMessageMapper);
        }

        @Bean
        public IotDevicePropertyStore iotDevicePropertyStore(IotDevicePropertyPgMapper devicePropertyMapper) {
            return new PostgresDevicePropertyStore(devicePropertyMapper);
        }

    }

    /**
     * TDengine 时序存储
     *
     * 需要在 spring.datasource.dynamic.datasource 下额外配置名为 tdengine 的数据源（见 application-local.yaml 注释）。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = PROPERTY_PREFIX, name = "type", havingValue = TYPE_TDENGINE)
    @MapperScan(basePackageClasses = IotDeviceMessageMapper.class,
            lazyInitialization = "${mybatis.lazy-initialization:false}")
    public static class TDengineTimeseriesConfiguration {

        @Bean
        public IotDeviceMessageStore iotDeviceMessageStore(IotDeviceMessageMapper deviceMessageMapper) {
            return new TDengineDeviceMessageStore(deviceMessageMapper);
        }

        @Bean
        public IotDevicePropertyStore iotDevicePropertyStore(IotDevicePropertyMapper devicePropertyMapper) {
            return new TDengineDevicePropertyStore(devicePropertyMapper);
        }

        @Bean
        public TDengineTableInitRunner tdengineTableInitRunner(IotDeviceMessageStore deviceMessageStore) {
            return new TDengineTableInitRunner(deviceMessageStore);
        }

    }

}
