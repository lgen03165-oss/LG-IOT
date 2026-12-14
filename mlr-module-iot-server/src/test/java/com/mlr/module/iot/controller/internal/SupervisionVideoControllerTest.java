package com.mlr.module.iot.controller.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import cn.nqkj.mlr.runtime.security.InternalScope;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.*;
import org.springframework.security.access.AccessDeniedException;

class SupervisionVideoControllerTest {
    final VideoChannelService channels=mock(VideoChannelService.class);
    final VideoRuntimeService runtime=mock(VideoRuntimeService.class);
    final SupervisionVideoController controller=new SupervisionVideoController(channels,runtime);
    final MockHttpServletRequest request=new MockHttpServletRequest();final MockHttpServletResponse response=new MockHttpServletResponse();
    @AfterEach void clear(){TenantContextHolder.clear();}
    @Test void noMachineScopeOrWrongCallerCannotRead(){
        assertThrows(AccessDeniedException.class,()->controller.channel(request,response,42L));
        request.setAttribute(InternalScope.class.getName(),new InternalScope("other",124,Set.of("supervision-read")));
        assertThrows(AccessDeniedException.class,()->controller.channel(request,response,42L));verifyNoInteractions(channels,runtime);
    }
    @Test void metadataIsReadInsideExactTenantAndRestoresOuterIgnoreState(){
        TenantContextHolder.setTenantId(126L);TenantContextHolder.setIgnore(true);
        request.setAttribute(InternalScope.class.getName(),new InternalScope("workmanagement",124,Set.of("supervision-read")));
        when(channels.getChannel(42L)).thenAnswer(i->{assertEquals(124L,TenantContextHolder.getRequiredTenantId());assertFalse(TenantContextHolder.isIgnore());var row=new VideoChannelDO();row.setId(42L);row.setName("原通道");row.setCustomName("场所东门");row.setOnline(true);return row;});
        var result=controller.channel(request,response,42L);
        assertEquals(0,result.getCode());assertEquals("private, no-store",response.getHeader("Cache-Control"));
        assertEquals(126L,TenantContextHolder.getRequiredTenantId());assertTrue(TenantContextHolder.isIgnore());verifyNoInteractions(runtime);
    }
}
