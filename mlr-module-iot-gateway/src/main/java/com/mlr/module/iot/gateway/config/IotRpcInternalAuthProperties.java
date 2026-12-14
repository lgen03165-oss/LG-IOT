package com.mlr.module.iot.gateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 网关调用 iot {@code /rpc-api/**} 时使用的集群成员签名配置。
 *
 * <p>配置键与各业务服务的 {@code mlr.security.internal-auth.secret} 保持一致，密钥只由部署环境注入
 * （dev 宿主机编排、生产 Secret），不在代码或配置文件中给默认值。本网关不引入安全 starter，故单独绑定。
 */
@ConfigurationProperties(prefix = "mlr.security.internal-auth")
@Data
public class IotRpcInternalAuthProperties {

    /** 集群共享密钥；未配置或不足 32 字节时不签名，服务端处于 LOG_ONLY 时仍可调用。 */
    private String secret;

}
