package com.popcon.member.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * [M-09] 소셜 로그인이 끝나면 React 화면으로 돌려보낸다.
 * 성공: ?social=done (화면이 /api/auth/me 로 로그인 상태를 다시 읽는다)
 * 실패: ?socialError=문구 (화면이 로그인 창에 보여 준다)
 * 확인 대기: ?socialPending=1 (화면이 "로그인할까요?" / "가입할까요?"를 묻는다)
 * [M-05] 계정 연결: ?tab=my&socialLinked=KAKAO 또는 ?tab=my&socialLinkError=문구 (로그인 상태는 그대로)
 */
@Component
public class SocialLoginHandlers {

    private final String frontendPath;

    public SocialLoginHandlers(@Value("${popcon.frontend-path}") String frontendPath) {
        this.frontendPath = frontendPath;
    }

    public AuthenticationSuccessHandler success() {
        return (request, response, authentication) -> {
            // 세션 무효화 기준 시각과 비교할 로그인 시각 (SessionEpochService)
            SessionEpochService.stamp(request);
            redirect(request, response, "social=done");
        };
    }

    /** 확인 대기(이미 가입됨 / 가입 안 됨)는 ?socialPending=1 로 보내 화면이 사용자에게 묻게 한다 */
    public AuthenticationFailureHandler failure() {
        return (request, response, exception) -> {
            // [M-05] 내 정보에서 시작한 연결: 로그인 상태는 그대로 두고 내 정보 화면으로 돌아간다
            if (exception instanceof OAuth2AuthenticationException e
                    && SocialOAuth2UserService.LINKED_RESULT.equals(e.getError().getErrorCode())) {
                redirect(request, response, "tab=my&socialLinked="
                        + URLEncoder.encode(String.valueOf(e.getError().getDescription()), StandardCharsets.UTF_8));
                return;
            }
            if (exception instanceof OAuth2AuthenticationException e
                    && SocialOAuth2UserService.LINK_REJECTED.equals(e.getError().getErrorCode())) {
                redirect(request, response, "tab=my&socialLinkError="
                        + URLEncoder.encode(String.valueOf(e.getError().getDescription()), StandardCharsets.UTF_8));
                return;
            }
            if (exception instanceof OAuth2AuthenticationException e
                    && SocialOAuth2UserService.PENDING_ERROR.equals(e.getError().getErrorCode())) {
                redirect(request, response, "socialPending=1");
                return;
            }
            redirect(request, response, "socialError=" + URLEncoder.encode(messageOf(exception), StandardCharsets.UTF_8));
        };
    }

    static String messageOf(AuthenticationException exception) {
        if (exception instanceof OAuth2AuthenticationException e
                && SocialOAuth2UserService.REJECTED_ERROR.equals(e.getError().getErrorCode())
                && e.getError().getDescription() != null) {
            return e.getError().getDescription();
        }
        // 사용자가 동의 화면에서 취소(access_denied)했거나 소셜 서비스 응답이 잘못된 경우
        return "소셜 로그인을 마치지 못했어요. 다시 시도해 주세요.";
    }

    private void redirect(HttpServletRequest request, HttpServletResponse response, String query) throws IOException {
        response.sendRedirect(request.getContextPath() + frontendPath + "?" + query);
    }
}
