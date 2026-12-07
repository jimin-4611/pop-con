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
    private final ClientIpLimiter ipLimiter;

    public LoginFailureHandler(MemberService memberService, ClientIpLimiter ipLimiter) {
        this.memberService = memberService;
        this.ipLimiter = ipLimiter;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException, ServletException {
        // [M-02] IP별 실패 횟수 (계정별 잠금과 별개). 한도에 차면 LoginIpThrottleFilter가 다음 시도부터 막는다
        ipLimiter.recordLoginFailure(request.getRemoteAddr());
        String reason;
        if (exception instanceof LockedException) {
            reason = "locked";
        } else if (exception instanceof DisabledException) {
            reason = "disabled";
        } else {
            reason = "bad";
            if (exception instanceof BadCredentialsException) {
                // 기본 로그인 폼(대기실 실습)은 username, 예전 화면은 loginId 파라미터를 쓴다
                String loginId = request.getParameter("loginId") != null
                        ? request.getParameter("loginId") : request.getParameter("username");
                if (memberService.recordLoginFailure(loginId)) {
                    reason = "locked"; // 이번 실패로 잠겼으면 바로 알린다
                }
            }
        }
        getRedirectStrategy().sendRedirect(request, response, "/login?error=" + reason);
    }
}
