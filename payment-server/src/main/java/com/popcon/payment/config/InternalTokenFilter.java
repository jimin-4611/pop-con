package com.popcon.payment.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * [T-07] 내부 API(/internal/**) 호출 인증. 메인 앱과 같은 공유 비밀값(POPCON_INTERNAL_TOKEN)을 헤더로 받아야 통과한다.
 * 비밀값이 설정되지 않았으면 모든 내부 호출을 막는다 (실수로 열린 채 배포되지 않게).
 * TODO(확인 필요): 운영 배포 시 mTLS 등 더 강한 방식이 필요한지 결정
 */
@Component
@Profile("payment")
public class InternalTokenFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Internal-Token";

    private final byte[] expected;

    public InternalTokenFilter(Environment env) {
        String token = env.getProperty("popcon.internal-token", "");
        this.expected = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String given = request.getHeader(HEADER);
        boolean ok = expected.length > 0 && given != null
                && MessageDigest.isEqual(expected, given.getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"message\":\"내부 호출 인증 실패\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
