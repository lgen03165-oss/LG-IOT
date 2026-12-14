package com.mlr.module.iot.gateway.protocol.emqx.handler.upstream;
import cn.hutool.extra.spring.SpringUtil;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.RoutingContext;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
/** ACL保持订阅、发布、无法识别三态，不把缺失动作当成发布授权。 */
class IotEmqxAclRegressionTest {
    @Test void parsesNumericAndTextActionsWithoutClassCast() {
        for(Object value : java.util.List.of(1,"1","subscribe")) assertEquals(IotEmqxAuthEventHandler.AclAction.SUBSCRIBE,
                IotEmqxAuthEventHandler.parseAclSubscribeFlag(new JsonObject().put("access",value)));
        for(Object value : java.util.List.of(2,"2","publish")) assertEquals(IotEmqxAuthEventHandler.AclAction.PUBLISH,
                IotEmqxAuthEventHandler.parseAclSubscribeFlag(new JsonObject().put("access",value)));
        assertEquals(IotEmqxAuthEventHandler.AclAction.UNKNOWN,IotEmqxAuthEventHandler.parseAclSubscribeFlag(new JsonObject()));
        assertEquals(IotEmqxAuthEventHandler.AclAction.UNKNOWN,IotEmqxAuthEventHandler.parseAclSubscribeFlag(new JsonObject().put("access","unknown")));
        assertEquals(IotEmqxAuthEventHandler.AclAction.SUBSCRIBE,IotEmqxAuthEventHandler.parseAclSubscribeFlag(new JsonObject().put("action","subscribe")));
    }
    @Test void unknownActionRespondsIgnoreRatherThanAllow() {
        try(var spring = mockStatic(SpringUtil.class)) {
            var handler = new IotEmqxAuthEventHandler("test",null);
            var context = mock(RoutingContext.class,RETURNS_DEEP_STUBS);
            when(context.body().asJsonObject()).thenReturn(new JsonObject().put("username","device&product")
                    .put("topic","/sys/product/device/thing/property/post").put("access","unknown"));
            handler.handleAcl(context);
            var response = org.mockito.ArgumentCaptor.forClass(String.class);
            verify(context.response().setStatusCode(200).putHeader("Content-Type","application/json; charset=utf-8")).end(response.capture());
            assertEquals("ignore",new JsonObject(response.getValue()).getString("result"));
        }
    }
    @Test void publishRecognizesNumericStringAndDeniesOtherDeviceTopic() {
        try(var spring = mockStatic(SpringUtil.class)) {
            var handler = new IotEmqxAuthEventHandler("test",null);
            var context = mock(RoutingContext.class,RETURNS_DEEP_STUBS);
            when(context.body().asJsonObject()).thenReturn(new JsonObject().put("username","device&product")
                    .put("topic","/sys/product/other/thing/property/post").put("access","2"));
            handler.handleAcl(context);
            var response = org.mockito.ArgumentCaptor.forClass(String.class);
            verify(context.response().setStatusCode(200).putHeader("Content-Type","application/json; charset=utf-8")).end(response.capture());
            assertEquals("deny",new JsonObject(response.getValue()).getString("result"));
        }
    }
}
