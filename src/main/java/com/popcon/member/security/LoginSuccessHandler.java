package com.popcon.member.security;

import com.popcon.member.service.MemberService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/** 로그인 성공: 실패 횟수 초기화 후 원래 가려던 곳으로 */
@Component
public class LoginSuccessHandler extends SavedRequestAwareAuthenticationSuccessHandler {

    private final MemberService memberService;

    public LoginSuccessHandler(MemberService memberService) {
        this.memberService = memberService;
        setDefaultTargetUrl("/");
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws ServletException, IOException {
        if (authentication.getPrincipal() instanceof LoginMember member) {
            memberService.recordLoginSuccess(member.getMemberId());
        }
        // 세션 무효화 기준 시각과 비교할 로그인 시각 (SessionEpochService)
        SessionEpochService.stamp(request);
        super.onAuthenticationSuccess(request, response, authentication);
    }
}
