package com.mlr.module.iot.service.video.alarm;

import com.mlr.framework.mybatis.core.util.JdbcUtils;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO;
import com.mlr.module.iot.dal.mysql.video.alarm.VideoAlarmMapper;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class VideoAlarmTargetFilterTest {
    @Test
    void targetTypeAcceptsOnlyExplicitPersonOrVehicleAndKeepsOldRequestsCompatible() {
        try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var request = new VideoAlarmPageReqVO();
            for (String type : new String[] {null, "PERSON", "VEHICLE"}) {
                request.setTargetType(type);
                assertTrue(factory.getValidator().validateProperty(request, "targetType").isEmpty());
            }
            for (String type : List.of("", "CAR", "PERSON,VEHICLE", "VEHICLE' OR 1=1")) {
                request.setTargetType(type);
                assertFalse(factory.getValidator().validateProperty(request, "targetType").isEmpty());
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void filterIsBoundToStructuredTargetInTheSameQueryAsPagination() {
        var configuration = new MybatisConfiguration();
        configuration.addMapper(VideoAlarmMapper.class);
        for (var database : List.of(DbType.POSTGRE_SQL, DbType.MYSQL)) {
            try (var jdbc = mockStatic(JdbcUtils.class)) {
                jdbc.when(JdbcUtils::getDbType).thenReturn(database);
                var mapper = mock(VideoAlarmMapper.class, CALLS_REAL_METHODS);
                doAnswer(call -> {
                    var query = (LambdaQueryWrapper<VideoAlarmDO>) call.getArgument(1);
                    String sql = query.getSqlSegment();
                    assertTrue(sql.contains("targetType"));
                    assertFalse(sql.contains("VEHICLE"));
                    assertFalse(sql.contains("alarm_description"));
                    assertTrue(query.getParamNameValuePairs().containsValue("VEHICLE"));
                    assertTrue(query.getParamNameValuePairs().containsValue(3L));
                    assertTrue(sql.contains(database == DbType.POSTGRE_SQL ? "string_to_array" : "FIND_IN_SET"));
                    return call.getArgument(0);
                }).when(mapper).selectPage(any(IPage.class), any());
                var request = new VideoAlarmPageReqVO();
                request.setChannelId(3L);
                request.setTargetType("VEHICLE");
                mapper.selectPage(request);
                verify(mapper).selectPage(any(IPage.class), any());
            }
        }
    }
}
