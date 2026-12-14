package com.mlr.module.iot.framework.tdengine.config;

import com.mlr.module.iot.dal.timeseries.IotDeviceMessageStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

/**
 * TDengine 表初始化
 *
 * 只在 mlr.iot.timeseries.type = tdengine 时由
 * {@link com.mlr.module.iot.framework.timeseries.config.IotTimeseriesConfiguration} 注册；
 * 默认的 PostgreSQL 模式下不存在本 Bean，不会连接 TDengine，也不会退出进程。
 *
 * @author alwayssuper
 */
@RequiredArgsConstructor
@Slf4j
public class TDengineTableInitRunner implements ApplicationRunner {

    private final IotDeviceMessageStore deviceMessageStore;

    @Override
    public void run(ApplicationArguments args) {
        try {
            // 初始化设备消息表
            deviceMessageStore.initialize();
        } catch (Exception ex) {
            // 初始化失败时打印错误消息并退出系统
            log.error("[run][TDengine初始化设备消息表结构失败，系统无法正常运行，即将退出]", ex);
            System.exit(1);
        }
    }

}
