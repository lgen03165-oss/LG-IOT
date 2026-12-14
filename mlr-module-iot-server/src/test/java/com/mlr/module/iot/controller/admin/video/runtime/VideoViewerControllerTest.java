package com.mlr.module.iot.controller.admin.video.runtime;

import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 校验管理端可使用业务字段申请和恢复观看租约。 */
class VideoViewerControllerTest {

    @AfterEach
    void clearLogin() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void acquireAndRecoverAcceptBusinessFields() throws Exception {
        SecurityFrameworkUtils.setLoginUser(new LoginUser().setId(42L), new MockHttpServletRequest());
        var service = mock(VideoRuntimeService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new VideoRuntimeController(service, null, null, null)).build();

        mvc.perform(post("/iot/video/runtime/viewer/acquire")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"channelId":157,"streamProfile":"DEFAULT"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        verify(service).acquireViewer(157L, "DEFAULT", 42L);

        mvc.perform(post("/iot/video/runtime/viewer/recover")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"leaseId":"old-lease"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        verify(service).recoverViewer("old-lease", 42L);
    }
}
