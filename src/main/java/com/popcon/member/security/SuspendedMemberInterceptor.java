package com.popcon.member.security;

import com.popcon.member.domain.Member;
import com.popcon.member.mapper.MemberMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * [A-02] 정지(SUSPENDED) 계정 제한 (AGENTS.md 7장: 로그인은 되지만 기존 예매 조회·티켓 표시·취소만 가능).
 * 조회(GET)는 두고, 상태를 바꾸는 요청을 403으로 막는다. 세션의 상태는 로그인 시점 값이라 DB로 다시 본다.
 * TODO(확인 필요): 예매 취소 API가 생기면 ALLOWED_PREFIXES에 추가해야 정지 회원이 취소할 수 있다.
 */
@Component
public class SuspendedMemberInterceptor implements HandlerInterceptor {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");
    private static final Set<String> ALLOWED_PREFIXES = Set.of("/api/auth/");

    private final MemberMapper memberMapper;

    public SuspendedMemberInterceptor(MemberMapper memberMapper) {
        this.memberMapper = memberMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (SAFE_METHODS.contains(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (ALLOWED_PREFIXES.stream().anyMatch(path::startsWith)) {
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
}
