package com.popcon.member.security;

import com.popcon.member.service.MemberService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/** 로그인 실패: 비밀번호 오류면 실패 횟수를 올리고, 이유별로 화면 메시지를 나눈다 */
@Component
public class LoginFailureHandler extends SimpleUrlAuthenticationFailureHandler {

    private final MemberService memberService;

    public LoginFailureHandler(MemberService memberService) {
        this.memberService = memberService;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException, ServletException {
        String reason;
        if (exception instanceof LockedException) {
            reason = "locked";
        } else if (exception instanceof DisabledException) {
            reason = "disabled";
        } else {
            reason = "bad";
            if (exception instanceof BadCredentialsException) {
                memberService.recordLoginFailure(request.getParameter("loginId"));
            }
        }
        getRedirectStrategy().sendRedirect(request, response, "/login?error=" + reason);
    }
}
