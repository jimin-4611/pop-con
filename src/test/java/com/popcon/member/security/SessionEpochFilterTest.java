package com.popcon.member.security;

import com.popcon.member.domain.Member;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-03][M-05][A-02] 기준 시각 전에 로그인한 세션은 끊고, API 요청에는 401로 답한다 */
class SessionEpochFilterTest {

    private SessionEpochService sessionEpochs;
    private SessionEpochFilter filter;

    @BeforeEach
    void setUp() {
        sessionEpochs = mock(SessionEpochService.class);
        filter = new SessionEpochFilter(sessionEpochs);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 끊긴_세션의_API_요청은_401이고_세션과_로그인_정보가_지워진다() throws Exception {
        MockHttpSession session = login();
        when(sessionEpochs.isRevoked(1L, session)).thenReturn(true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request("GET", "/api/my/profile", session), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).isEmpty();
        assertThat(chain.getRequest()).isNull();
        assertThat(session.isInvalid()).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void 끊긴_세션으로_로그인_API를_부르면_비로그인_상태로_그대로_진행한다() throws Exception {
        MockHttpSession session = login();
        when(sessionEpochs.isRevoked(1L, session)).thenReturn(true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request("POST", "/api/auth/login", session), response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(session.isInvalid()).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void 끊긴_세션의_화면_요청은_비로그인_상태로_진행한다() throws Exception {
        MockHttpSession session = login();
        when(sessionEpochs.isRevoked(1L, session)).thenReturn(true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request("GET", "/admin/console", session), response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void 유효한_세션은_그대로_통과한다() throws Exception {
        MockHttpSession session = login();
        when(sessionEpochs.isRevoked(1L, session)).thenReturn(false);
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request("GET", "/api/my/profile", session), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(session.isInvalid()).isFalse();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
    }

    @Test
    void 로그인하지_않은_요청은_기준_시각을_보지_않는다() throws Exception {
        MockFilterChain chain = new MockFilterChain();

        // 세션이 없는 요청
        filter.doFilter(new MockHttpServletRequest("GET", "/api/events"), new MockHttpServletResponse(), chain);
        // 세션은 있지만 로그인하지 않은 요청
        MockFilterChain second = new MockFilterChain();
        filter.doFilter(request("GET", "/api/events", new MockHttpSession()), new MockHttpServletResponse(), second);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(second.getRequest()).isNotNull();
        verify(sessionEpochs, never()).isRevoked(anyLong(), any());
    }

    @Test
    void 확인_중_오류가_나면_세션을_그대로_둔다() throws Exception {
        MockHttpSession session = login();
        when(sessionEpochs.isRevoked(1L, session)).thenThrow(new IllegalStateException("boom"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request("GET", "/api/my/profile", session), response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(session.isInvalid()).isFalse();
    }

    @Test
    void 정적_파일_요청은_세션을_읽지_않는다() throws Exception {
        MockHttpSession session = login();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request("GET", "/popspot/assets/index.js", session), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
        verify(sessionEpochs, never()).isRevoked(anyLong(), any());
    }

    private static MockHttpServletRequest request(String method, String uri, MockHttpSession session) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setSession(session);
        return request;
    }

    /** 회원 1번으로 로그인한 세션 */
    private static MockHttpSession login() {
        Member m = new Member();
        m.setMemberId(1L);
        m.setLoginId("popcorn01");
        m.setPassword("hash");
        m.setNickname("팝콘");
        m.setRole("ROLE_USER");
        m.setStatus("ACTIVE");
        LoginMember principal = new LoginMember(m, true);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        return new MockHttpSession();
    }
}
