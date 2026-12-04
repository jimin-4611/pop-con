package com.popcon.member.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * [M-02] 기본 로그인 폼(POST /login)에도 IP별 로그인 실패 제한을 건다.
 * React 로그인(/api/auth/login)은 AuthApiController가 같은 {@link ClientIpLimiter}로 막는다. 이 필터가 없으면 폼 로그인이 우회로가 된다.
 * 빈으로 등록하지 않고 SecurityConfig가 로그인 처리 필터 앞에 직접 넣는다.
 */
public class LoginIpThrottleFilter extends OncePerRequestFilter {

    private final ClientIpLimiter limiter;

    public LoginIpThrottleFilter(ClientIpLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String contextPath = request.getContextPath() == null ? "" : request.getContextPath();
        return !"POST".equalsIgnoreCase(request.getMethod())
                || !(contextPath + "/login").equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (limiter.isLoginBlocked(request.getRemoteAddr())) {
            response.setStatus(429);
            response.setContentType(MediaType.TEXT_PLAIN_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(ClientIpLimiter.loginBlockedMessage());
            return;
        }
        chain.doFilter(request, response);
    }
}
