package com.mlr.module.iot.service.rule.data.action;

import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.dal.dataobject.rule.IotDataSinkDO;
import com.mlr.module.iot.dal.dataobject.rule.config.IotDataSinkHttpConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 数据流转资源关闭和请求异常的回归测试，不连接外部服务。 */
class IotDataSinkActionRegressionTest {
    @Test
    void closeWithoutDataSourceIsNoOp() {
        assertDoesNotThrow(() -> new IotDatabaseDataRuleAction().closeProducer(new JdbcTemplate()));
    }

    @Test
    void closeUsesTheSameDataSourceThatWasChecked() throws Exception {
        JdbcTemplate template = mock(JdbcTemplate.class);
        HikariDataSource dataSource = mock(HikariDataSource.class);
        when(template.getDataSource()).thenReturn(dataSource, null);
        new IotDatabaseDataRuleAction().closeProducer(template);
        verify(template).getDataSource();
        verify(dataSource).close();
    }

    @Test
    void httpServerErrorRetainsLogAndReturnBehavior() {
        assertHttpFailureHandled(new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR));
    }

    @Test
    void httpTransportErrorRetainsLogAndReturnBehavior() {
        assertHttpFailureHandled(new ResourceAccessException("测试连接失败"));
    }

    @Test
    void sendsConfiguredHeadersAndTenantWithoutChangingConfiguration() {
        RestTemplate template = mock(RestTemplate.class);
        when(template.exchange(anyString(), eq(HttpMethod.GET), any(HttpEntity.class), eq(String.class)))
                .thenReturn(org.springframework.http.ResponseEntity.ok("成功"));
        IotHttpDataSinkAction action = new IotHttpDataSinkAction();
        ReflectionTestUtils.setField(action, "restTemplate", template);
        IotDataSinkHttpConfig config = new IotDataSinkHttpConfig();
        config.setUrl("http://127.0.0.1/test");
        config.setMethod("GET");
        config.setHeaders(java.util.Map.of("X-Device-Source", "采集器"));
        action.execute(IotDeviceMessage.builder().tenantId(12L).build(),
                IotDataSinkDO.builder().config(config).build());
        org.mockito.ArgumentCaptor<HttpEntity> request = org.mockito.ArgumentCaptor.forClass(HttpEntity.class);
        verify(template).exchange(anyString(), eq(HttpMethod.GET), request.capture(), eq(String.class));
        assertEquals("采集器", request.getValue().getHeaders().getFirst("X-Device-Source"));
        assertEquals("12", request.getValue().getHeaders().getFirst(
                com.mlr.framework.web.core.util.WebFrameworkUtils.HEADER_TENANT_ID));
        assertEquals(java.util.Map.of("X-Device-Source", "采集器"), config.getHeaders());
    }

    private void assertHttpFailureHandled(RuntimeException failure) {
        RestTemplate template = mock(RestTemplate.class);
        when(template.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenThrow(failure);
        IotHttpDataSinkAction action = new IotHttpDataSinkAction();
        ReflectionTestUtils.setField(action, "restTemplate", template);
        IotDataSinkHttpConfig config = new IotDataSinkHttpConfig();
        config.setUrl("http://127.0.0.1/test");
        config.setMethod("POST");
        config.setBody("{}");
        IotDataSinkDO sink = IotDataSinkDO.builder().config(config).build();
        IotDeviceMessage message = IotDeviceMessage.builder().tenantId(1L).build();
        assertDoesNotThrow(() -> action.execute(message, sink));
        verify(template).exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class));
    }
}
