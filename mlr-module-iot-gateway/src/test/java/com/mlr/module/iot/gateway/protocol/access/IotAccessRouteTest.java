package com.mlr.module.iot.gateway.protocol.access;

import com.mlr.module.iot.core.biz.IotAccessRoutes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

/** 同端口多设备路由的歧义必须在发布前被拒绝，且与配置顺序无关。 */
class IotAccessRouteTest {
    @Test
    void sharedBusRequiresUniqueStationAndOneDriver() {
        var routes = new IotAccessRoutes();
        routes.register("127.0.0.1", null, false, "bus", "a", false, 1);
        routes.register("127.0.0.1", null, false, "bus", "a", false, 2);
        assertThrows(IllegalArgumentException.class, () ->
                routes.register("127.0.0.1", null, false, "bus", "a", false, 2));
        assertThrows(IllegalArgumentException.class, () ->
                routes.register("127.0.0.1", null, false, "bus", "b", false, 3));
        assertThrows(IllegalArgumentException.class, () ->
                routes.register("127.0.0.1", "AA", false, "second", "b", false, 3));
    }

    @Test
    void conflictingPrefixesInEitherOrder() {
        for (String prefix : new String[]{"AA", "AABB"}) {
            var routes = new IotAccessRoutes();
            routes.register("127.0.0.1", prefix, true, "first", "a", false, 1);
            String other = "AA".equals(prefix) ? "AABB" : "AA";
            assertThrows(IllegalArgumentException.class, () ->
                    routes.register("127.0.0.1", other, true, "second", "b", false, 1));
        }
    }

    @Test
    void differentPrefixesAllowDifferentDriversButPushIsExclusive() {
        var routes = new IotAccessRoutes();
        routes.register("127.0.0.1", "AA", true, "first", "a", true, 0);
        routes.register("127.0.0.1", "AB", false, "second", "b", false, 1);
        assertThrows(IllegalArgumentException.class, () ->
                routes.register("127.0.0.1", "AA", true, "first", "a", true, 1));
    }
}
