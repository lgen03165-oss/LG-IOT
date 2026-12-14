package com.mlr.module.iot.service.video.camera;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class VideoCameraEventsTest {
    private String event(String state, String target, int channel) {
        return "<EventNotificationAlert xmlns=\"http://www.hikvision.com/ver20/XMLSchema\"><eventState>" + state
                + "</eventState><channelID>" + channel + "</channelID><dateTime>2026-11-05T16:10:00+08:00</dateTime>"
                + "<eventType>VMD</eventType><targetType>" + target + "</targetType></EventNotificationAlert>";
    }
    @Test void activeTargetUsesDeviceFields() {
        assertEquals("PERSON", VideoCameraEvents.parse(event("active", "human", 1), 1).get("targetType"));
        assertEquals("VEHICLE", VideoCameraEvents.parse(event("active", "vehicle", 1), 1).get("targetType"));
        assertEquals("PERSON,VEHICLE", VideoCameraEvents.parse(event("active", "human,vehicle", 1), 1).get("targetType"));
    }
    @Test void heartbeatOtherChannelAndUnclassifiedMotionNeverBecomePerson() {
        assertTrue(VideoCameraEvents.parse(event("inactive", "human", 1), 1).isEmpty());
        assertTrue(VideoCameraEvents.parse(event("active", "human", 2), 1).isEmpty());
        assertTrue(VideoCameraEvents.parse(event("active", "", 1), 1).isEmpty());
        assertTrue(VideoCameraEvents.parse(event("active", "all", 1), 1).isEmpty());
    }
    @Test void externalEntitiesAndMalformedTimeAreRejected() {
        assertTrue(VideoCameraEvents.parse("<!DOCTYPE a [<!ENTITY x SYSTEM 'file:///etc/passwd'>]>" + event("active", "human", 1), 1).isEmpty());
        assertTrue(VideoCameraEvents.parse(event("active", "human", 1).replace("2026-11-05T16:10:00+08:00", "无效"), 1).isEmpty());
    }
}
