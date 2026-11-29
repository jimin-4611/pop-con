package com.popcon.member.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** [M-09] 소셜 서비스 등록과 매번 로그인 화면 옵션 */
class SocialLoginRegistrationsTest {

    private static SocialLoginRegistrations of(boolean forceLogin, String kakaoId, String kakaoSecret) {
        return new SocialLoginRegistrations("http://localhost:8080/", forceLogin,
                kakaoId, kakaoSecret, "profile_nickname",
                "naver-id", "naver-secret", "", "");
    }

    @Test
    void 아이디와_시크릿이_둘_다_있는_서비스만_켜진다() {
        SocialLoginRegistrations r = of(true, "kakao-id", "");

        assertThat(r.enabledIds()).containsExactly("naver");
        assertThat(r.list().get(0).getRedirectUri()).isEqualTo("http://localhost:8080/login/oauth2/code/{registrationId}");
    }

    @Test
    void 매번_로그인이_켜져_있으면_서비스별_값을_붙인다() {
        SocialLoginRegistrations r = of(true, "kakao-id", "kakao-secret");

        assertThat(r.extraAuthorizationParameters("kakao")).containsEntry("prompt", "login");
        assertThat(r.extraAuthorizationParameters("google")).containsEntry("prompt", "select_account");
        assertThat(r.extraAuthorizationParameters("naver")).containsEntry("auth_type", "reauthenticate");
    }

    @Test
    void 매번_로그인을_끄면_아무_값도_붙이지_않는다() {
        SocialLoginRegistrations r = of(false, "kakao-id", "kakao-secret");

        assertThat(r.extraAuthorizationParameters("kakao")).isEmpty();
    }
}
