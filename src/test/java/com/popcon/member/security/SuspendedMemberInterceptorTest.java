package com.popcon.member.security;

import com.popcon.member.domain.Member;
import com.popcon.member.mapper.MemberMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** [A-02] 정지 회원은 조회·티켓 표시·예매 취소만 (AGENTS.md 7장) */
class SuspendedMemberInterceptorTest {

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 조회와_예매_취소는_통과한다() {
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("GET", "/api/my/reservations")).isTrue();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("GET", "/api/my/tickets/3/qr")).isTrue();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/reservations/12/cancel")).isTrue();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/auth/login")).isTrue();
    }

    @Test
    void 그_밖의_쓰기_요청은_막는다() {
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/tickets/3/transfers")).isFalse();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("PUT", "/api/my/profile")).isFalse();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/withdraw")).isFalse();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("DELETE", "/api/my/reservations/12/cancel")).isFalse();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/reservations/12/cancel/x")).isFalse();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/booking/hold")).isFalse();
    }

    @Test
    void 정지_회원의_막힌_요청은_403() throws Exception {
        MemberMapper mapper = mock(MemberMapper.class);
        Member suspended = member("SUSPENDED");
        when(mapper.findStatusById(1L)).thenReturn("SUSPENDED");
        LoginMember principal = new LoginMember(suspended, true);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        SuspendedMemberInterceptor interceptor = new SuspendedMemberInterceptor(mapper);

        MockHttpServletResponse blocked = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(new MockHttpServletRequest("PUT", "/api/my/profile"), blocked, null)).isFalse();
        assertThat(blocked.getStatus()).isEqualTo(403);

        MockHttpServletResponse cancel = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(new MockHttpServletRequest("POST", "/api/my/reservations/5/cancel"), cancel, null))
                .isTrue();
    }

    @Test
    void 일반_회원은_막지_않는다() throws Exception {
        MemberMapper mapper = mock(MemberMapper.class);
        Member active = member("ACTIVE");
        when(mapper.findStatusById(1L)).thenReturn("ACTIVE");
        LoginMember principal = new LoginMember(active, true);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));

        assertThat(new SuspendedMemberInterceptor(mapper)
                .preHandle(new MockHttpServletRequest("PUT", "/api/my/profile"), new MockHttpServletResponse(), null))
                .isTrue();
    }

    private static Member member(String status) {
        Member m = new Member();
        m.setMemberId(1L);
        m.setLoginId("popcorn01");
        m.setPassword("hash");
        m.setNickname("팝콘");
        m.setRole("ROLE_USER");
        m.setStatus(status);
        return m;
    }
}
