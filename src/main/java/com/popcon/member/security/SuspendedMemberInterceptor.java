package com.popcon.member.security;

import com.popcon.member.domain.Member;
import com.popcon.member.mapper.MemberMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * [A-02] 정지(SUSPENDED) 계정 제한 (AGENTS.md 7장: 로그인은 되지만 기존 예매 조회·티켓 표시·취소만 가능).
 * <ul>
 *   <li>조회(GET·HEAD·OPTIONS)는 모두 둔다: 내 예매 조회(GET /api/my/**), 티켓 QR 표시, 행사 둘러보기</li>
 *   <li>상태를 바꾸는 요청은 {@link #ALLOWED_WRITES}만 통과: 로그인·로그아웃·인증(/api/auth/**),
 *       예매 취소(POST /api/my/reservations/{id}/cancel, T-10)</li>
 *   <li>나머지(새 예매·양도·찜·내 정보 수정·탈퇴 등)는 403</li>
 * </ul>
 * 세션의 상태는 로그인 시점 값이라 DB로 다시 본다.
 * TODO(확인 필요): 진행 중인 양도 철회·거절(POST /api/my/transfers/{id}/cancel, decline)도 정지 회원에게 열어 줄지.
 *                  지금은 막혀 있고, 양도는 기한이 지나면 자동으로 만료된다.
 */
@Component
public class SuspendedMemberInterceptor implements HandlerInterceptor {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    /** 정지 회원도 할 수 있는 쓰기 요청 (메서드, 경로 패턴) */
    static final List<Rule> ALLOWED_WRITES = List.of(
            new Rule(null, "/api/auth/**"),
            new Rule("POST", "/api/my/reservations/{reservationId}/cancel"));

    record Rule(String method, String pattern) {
        boolean matches(String requestMethod, String path) {
            return (method == null || method.equals(requestMethod)) && PATHS.match(pattern, path);
        }
    }

    private static final AntPathMatcher PATHS = new AntPathMatcher();

    private final MemberMapper memberMapper;

    public SuspendedMemberInterceptor(MemberMapper memberMapper) {
        this.memberMapper = memberMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (isAllowedForSuspended(request.getMethod(),
                request.getRequestURI().substring(request.getContextPath().length()))) {
            return true;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof LoginMember loginMember)) {
            return true;
        }
        Member member = memberMapper.findById(loginMember.getMemberId());
        if (member == null || !"SUSPENDED".equals(member.getStatus())) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"message\":\"정지된 계정은 기존 예매 조회와 취소만 할 수 있습니다.\"}");
        return false;
    }

    /** 정지 회원이라도 통과시키는 요청인지 */
    static boolean isAllowedForSuspended(String method, String path) {
        if (SAFE_METHODS.contains(method)) {
            return true;
        }
        return ALLOWED_WRITES.stream().anyMatch(rule -> rule.matches(method, path));
    }
}
