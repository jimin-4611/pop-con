package com.popcon.member.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * [M-03][M-05][A-02] 비밀번호 재설정·변경, 탈퇴, 관리자 정지·권한 변경 전에 로그인한 세션을 끊는다
 * ({@link SessionEpochService}). 보안 필터 체인에서 세션의 로그인 정보를 읽은 바로 뒤에 돈다.
 * <ul>
 *   <li>/api/** 요청이면 로그인 안 된 API 호출과 같은 401(본문 없음)로 답한다 (SecurityConfig의 HttpStatusEntryPoint와 같은 모양)</li>
 *   <li>/api/auth/** (로그인·내 정보 확인 등)와 화면 요청은 비로그인 상태로 그대로 진행한다. 끊긴 직후 바로 다시 로그인할 수 있어야 한다</li>
 *   <li>확인 중 오류가 나면 세션을 끊지 않고 그대로 진행한다</li>
 * </ul>
 * 빈으로 등록하지 않는다 (서블릿 필터로도 등록되면 로그인 정보를 읽기 전에 한 번 돌고 끝난다). SecurityConfig가 직접 만든다.
 */
public class SessionEpochFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(SessionEpochFilter.class);

    private final SessionEpochService sessionEpochs;

    public SessionEpochFilter(SessionEpochService sessionEpochs) {
        this.sessionEpochs = sessionEpochs;
    }

    /** 정적 파일(React 빌드 결과물, 올린 이미지)은 로그인과 무관하므로 세션을 읽지 않는다 */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = path(request);
        return path.startsWith("/popspot/") || path.startsWith("/uploads/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (revokeIfStale(request)) {
            String path = path(request);
            if (path.startsWith("/api/") && !path.startsWith("/api/auth/")) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    /** 오래된 세션이면 세션과 로그인 정보를 지우고 true */
    private boolean revokeIfStale(HttpServletRequest request) {
        try {
            HttpSession session = request.getSession(false);
            if (session == null) {
                return false;
            }
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !(authentication.getPrincipal() instanceof LoginMember member)
                    || member.getMemberId() == null) {
                return false;
            }
            if (!sessionEpochs.isRevoked(member.getMemberId(), session)) {
                return false;
            }
            session.invalidate();
            SecurityContextHolder.clearContext();
            log.info("[M] 기준 시각 전에 로그인한 세션을 끊었습니다 memberId={}", member.getMemberId());
            return true;
        } catch (RuntimeException e) {
            log.warn("[M] 세션 기준 시각 확인 실패 - 세션을 그대로 둡니다: {}", e.toString());
            return false;
        }
    }

    private static String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        return contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)
                ? uri.substring(contextPath.length()) : uri;
    }
}
