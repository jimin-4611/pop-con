package com.popcon.notification.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.notification.service.NotificationService;
import com.popcon.notification.service.NotificationStreamService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

/** [N-05] 알림이 없어도 연결 유지 신호를 보내, 프록시(nginx 30초)가 조용한 SSE 연결을 끊지 않게 한다 */
class NotificationStreamHeartbeatTest {
    private static final long MEMBER = 1L;

    private NotificationStreamService stream;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        NotificationService notifications = mock(NotificationService.class);
        when(notifications.countUnread(MEMBER)).thenReturn(0L);
        stream = new NotificationStreamService(notifications);
        mvc = MockMvcBuilders.standaloneSetup(new NotificationController(notifications, stream))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
        LoginMember member = mock(LoginMember.class);
        when(member.getMemberId()).thenReturn(MEMBER);
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(member, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 연결_유지_신호를_주석_줄로_보낸다() throws Exception {
        MvcResult result = mvc.perform(get("/api/my/notifications/stream"))
                .andExpect(request().asyncStarted())
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain(":ping");

        stream.heartbeat();

        assertThat(result.getResponse().getContentAsString()).contains(":ping");
    }
}
