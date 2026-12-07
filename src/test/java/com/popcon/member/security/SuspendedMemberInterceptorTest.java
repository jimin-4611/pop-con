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
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/waitlists/3/purchase")).isFalse();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/lottery-entries/3/purchase")).isFalse();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/ticketing/9/waitlist")).isFalse();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/ticketing/9/lottery/entries")).isFalse();
    }

    @Test
    void 이미_가진_입장권_대기_응모의_취소와_포기는_통과한다() {
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/entry-purchases/7/cancel")).isTrue();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/waitlists/7/cancel")).isTrue();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/waitlists/7/decline")).isTrue();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/lottery-entries/7/cancel")).isTrue();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/my/lottery-entries/7/forfeit")).isTrue();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("DELETE", "/api/my/waitlists/7/cancel")).isFalse();
    }

    @Test
    void 인증_경로는_로그인_인증_재설정만_열고_소셜_추가_정보_입력은_막는다() {
        for (String path : new String[]{"/api/auth/login", "/api/auth/logout", "/api/auth/signup",
                "/api/auth/social/pending/confirm", "/api/auth/social/pending/cancel",
                "/api/auth/verify-email", "/api/auth/verify-email/resend", "/api/auth/find-id",
                "/api/auth/password-reset", "/api/auth/password-reset/check", "/api/auth/password-reset/confirm"}) {
            assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", path)).as(path).isTrue();
        }
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("GET", "/api/auth/csrf")).isTrue();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("GET", "/api/auth/me")).isTrue();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/auth/social/profile")).isFalse();
        assertThat(SuspendedMemberInterceptor.isAllowedForSuspended("POST", "/api/auth/anything-new")).isFalse();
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

        MockHttpServletResponse socialProfile = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(new MockHttpServletRequest("POST", "/api/auth/social/profile"), socialProfile, null))
                .isFalse();
        assertThat(socialProfile.getStatus()).isEqualTo(403);

        MockHttpServletResponse forfeit = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(new MockHttpServletRequest("POST", "/api/my/lottery-entries/5/forfeit"), forfeit, null))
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
