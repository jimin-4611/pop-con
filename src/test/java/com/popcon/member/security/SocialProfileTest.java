package com.popcon.member.security;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** [M-09] 소셜 서비스별 사용자 정보 읽기 */
class SocialProfileTest {

    @Test
    void 카카오_인증된_이메일과_닉네임을_읽는다() {
        Map<String, Object> attrs = Map.of(
                "id", 1234567890L,
                "kakao_account", Map.of(
                        "email", "kim@kakao.com",
                        "is_email_valid", true,
                        "is_email_verified", true,
                        "profile", Map.of("nickname", "팝콘러버")));

        SocialProfile p = SocialProfile.from("kakao", attrs);

        assertThat(p.provider()).isEqualTo("KAKAO");
        assertThat(p.providerUserId()).isEqualTo("1234567890");
        assertThat(p.email()).isEqualTo("kim@kakao.com");
        assertThat(p.emailVerified()).isTrue();
        assertThat(p.nickname()).isEqualTo("팝콘러버");
    }

    @Test
    void 카카오_이메일_동의가_없으면_이메일은_null이다() {
        SocialProfile p = SocialProfile.from("kakao", Map.of(
                "id", 1L, "kakao_account", Map.of("profile", Map.of("nickname", "닉"))));

        assertThat(p.email()).isNull();
        assertThat(p.emailVerified()).isFalse();
    }

    @Test
    void 네이버_이메일은_미인증으로_본다() {
        SocialProfile p = SocialProfile.from("naver", Map.of(
                "resultcode", "00",
                "response", Map.of("id", "naver-abc", "email", "lee@naver.com", "name", "이지우", "nickname", "jiwoo")));

        assertThat(p.provider()).isEqualTo("NAVER");
        assertThat(p.providerUserId()).isEqualTo("naver-abc");
        assertThat(p.email()).isEqualTo("lee@naver.com");
        assertThat(p.emailVerified()).isFalse();
        assertThat(p.name()).isEqualTo("이지우");
    }

    @Test
    void 구글_email_verified가_true면_인증된_이메일이다() {
        SocialProfile p = SocialProfile.from("google", Map.of(
                "sub", "g-123", "email", "park@gmail.com", "email_verified", true,
                "name", "박서준", "given_name", "서준"));

        assertThat(p.provider()).isEqualTo("GOOGLE");
        assertThat(p.providerUserId()).isEqualTo("g-123");
        assertThat(p.emailVerified()).isTrue();
        assertThat(p.nickname()).isEqualTo("서준");
    }
}
