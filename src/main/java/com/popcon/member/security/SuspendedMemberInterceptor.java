package com.popcon.member.security;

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
 *   <li>상태를 바꾸는 요청은 {@link #ALLOWED_WRITES}만 통과: 로그인·로그아웃, 이메일 인증, 아이디 찾기·비밀번호 재설정,
 *       그리고 이미 가진 예매·대기·응모의 취소·포기</li>
 *   <li>나머지(새 예매·양도·찜·내 정보 수정·소셜 추가 정보 입력·탈퇴 등)는 403</li>
 * </ul>
 * 세션의 상태는 로그인 시점 값이라 DB로 다시 본다.
 * TODO(확인 필요): 진행 중인 양도 철회·거절(POST /api/my/transfers/{id}/cancel, decline)도 정지 회원에게 열어 줄지.
 *                  지금은 막혀 있고, 양도는 기한이 지나면 자동으로 만료된다.
 */
@Component
public class SuspendedMemberInterceptor implements HandlerInterceptor {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    /**
     * 정지 회원도 할 수 있는 쓰기 요청 (메서드, 경로 패턴).
     * /api/auth/**를 통째로 열면 POST /api/auth/social/profile(이름·이메일·휴대폰 변경)까지 열려서 하나씩 적는다.
     */
    static final List<Rule> ALLOWED_WRITES = List.of(
            // [M-02] 로그인·로그아웃 (로그아웃은 보통 보안 필터가 먼저 처리해 여기까지 오지 않는다)
            new Rule("POST", "/api/auth/login"),
            new Rule("POST", "/api/auth/logout"),
            // [M-09] 소셜 로그인 확인 (예/아니오)
            new Rule("POST", "/api/auth/social/pending/confirm"),
            new Rule("POST", "/api/auth/social/pending/cancel"),
            // [M-01] 가입: 이 계정이 아니라 새 계정을 만드는 요청이다
            new Rule("POST", "/api/auth/signup"),
            // [M-10] 이메일 인증
            new Rule("POST", "/api/auth/verify-email"),
            new Rule("POST", "/api/auth/verify-email/resend"),
            // [M-03] 아이디 찾기·비밀번호 재설정
            new Rule("POST", "/api/auth/find-id"),
            new Rule("POST", "/api/auth/password-reset"),
            new Rule("POST", "/api/auth/password-reset/check"),
            new Rule("POST", "/api/auth/password-reset/confirm"),
            // [T-10] 예매 취소
            new Rule("POST", "/api/my/reservations/{reservationId}/cancel"),
            // [P] 입장권 구매 취소
            new Rule("POST", "/api/my/entry-purchases/{holdId}/cancel"),
            // [W] 대기 취소·구매권 포기. 막으면 구매권이 그대로 만료돼 만료 제재 횟수가 쌓인다
            new Rule("POST", "/api/my/waitlists/{waitlistId}/cancel"),
            new Rule("POST", "/api/my/waitlists/{waitlistId}/decline"),
            // [L] 응모 취소·당첨 포기. 막으면 당첨 좌석이 결제 기한(24시간) 동안 묶인다
            new Rule("POST", "/api/my/lottery-entries/{entryId}/cancel"),
            new Rule("POST", "/api/my/lottery-entries/{entryId}/forfeit"));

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
        // 로그인한 쓰기 요청마다 지나가므로 상태 한 컬럼만 읽는다. 정지는 바로 적용돼야 해서 캐시하지 않는다
        if (!"SUSPENDED".equals(memberMapper.findStatusById(loginMember.getMemberId()))) {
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
