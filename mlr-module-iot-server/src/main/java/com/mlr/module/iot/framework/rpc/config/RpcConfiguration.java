package com.mlr.module.iot.framework.rpc.config;

import com.mlr.module.system.api.dept.DeptApi;

import com.mlr.module.infra.api.file.FileApi;
import com.mlr.module.system.api.mail.MailSendApi;
import com.mlr.module.system.api.notify.NotifyMessageSendApi;
import com.mlr.module.system.api.notify.IotMonitorNoticeApi;
import com.mlr.module.system.api.sms.SmsSendApi;
import com.mlr.module.system.api.user.AdminUserApi;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Configuration;

@Configuration(value = "iotRpcConfiguration", proxyBeanMethods = false)
@EnableFeignClients(clients = {
        AdminUserApi.class, DeptApi.class, SmsSendApi.class, MailSendApi.class, NotifyMessageSendApi.class,

        // 视频截图与封面交给平台文件服务保存
        FileApi.class,
        // 设备监管通知按租户与渠道交给 System，在接收人权限复核后投递。
        IotMonitorNoticeApi.class
})
public class RpcConfiguration {
}
