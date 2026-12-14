package com.mlr.module.iot.gateway.protocol.coap.handler.upstream;
import org.eclipse.californium.core.coap.Option;
import org.eclipse.californium.core.coap.OptionSet;
import org.eclipse.californium.core.server.resources.CoapExchange;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
/** 自定义CoAP选项按照UTF-8解码，缺失选项仍返回空值。 */
class IotCoapTokenEncodingTest {
    @Test void decodesUtf8OptionAndPreservesMissingValue() {
        var handler=mock(IotCoapAbstractHandler.class,CALLS_REAL_METHODS);var exchange=mock(CoapExchange.class);
        when(exchange.getRequestOptions()).thenReturn(new OptionSet().addOption(new Option(IotCoapAbstractHandler.OPTION_TOKEN,"中文令牌".getBytes(StandardCharsets.UTF_8))));
        assertEquals("中文令牌",handler.getTokenFromOption(exchange));
        when(exchange.getRequestOptions()).thenReturn(new OptionSet());assertNull(handler.getTokenFromOption(exchange));
    }
}
