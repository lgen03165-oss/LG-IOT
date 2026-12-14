package com.mlr.module.iot.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 启动物联网协议网关，按运行配置启用设备监听并将消息转送到 IoT 服务。 */
@SpringBootApplication
public class MlrIotGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(MlrIotGatewayApplication.class, args);
    }

}
