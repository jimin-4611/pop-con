package com.popcon.member.security;

import java.io.Serializable;
import java.util.Map;

/**
 * [M-09] 소셜 서비스가 준 사용자 정보를 한 모양으로 바꾼 것.
 *
 * @param provider       KAKAO / NAVER / GOOGLE (member_social.provider)
 * @param providerUserId 소셜 서비스의 사용자 고유 ID
 * @param email          이메일. 사용자가 제공에 동의하지 않았으면 null
 * @param emailVerified  소셜 서비스가 인증을 확인한 이메일이면 true
 * @param name           이름 (없을 수 있음)
 * @param nickname       닉네임 (없을 수 있음)
 */
public record SocialProfile(String provider, String providerUserId, String email, boolean emailVerified,
                            String name, String nickname) implements Serializable {

    /** registrationId(kakao·naver·google)별로 사용자 정보 응답을 읽는다 */
    public static SocialProfile from(String registrationId, Map<String, Object> attributes) {
        return switch (registrationId) {
            case "kakao" -> kakao(attributes);
            case "naver" -> naver(attributes);
            case "google" -> google(attributes);
            default -> throw new IllegalArgumentException("지원하지 않는 소셜 로그인: " + registrationId);
        };
    }

    /** https://kapi.kakao.com/v2/user/me : { id, kakao_account: { email, is_email_valid, is_email_verified, name, profile: { nickname } } } */
    private static SocialProfile kakao(Map<String, Object> a) {
        Map<String, Object> account = map(a.get("kakao_account"));
        Map<String, Object> profile = map(account.get("profile"));
        String email = text(account.get("email"));
        boolean verified = email != null
                && Boolean.TRUE.equals(account.get("is_email_valid"))
                && Boolean.TRUE.equals(account.get("is_email_verified"));
        return new SocialProfile("KAKAO", text(a.get("id")), email, verified,
                text(account.get("name")), text(profile.get("nickname")));
    }

    /**
     * https://openapi.naver.com/v1/nid/me : { response: { id, email, name, nickname } }
     * 네이버는 이메일 인증 여부를 주지 않으므로 미인증으로 보고 우리 인증 메일(M-10)을 보낸다.
     */
    private static SocialProfile naver(Map<String, Object> a) {
        Map<String, Object> r = map(a.get("response"));
        return new SocialProfile("NAVER", text(r.get("id")), text(r.get("email")), false,
                text(r.get("name")), text(r.get("nickname")));
    }

    /** https://www.googleapis.com/oauth2/v3/userinfo : { sub, email, email_verified, name } */
    private static SocialProfile google(Map<String, Object> a) {
        String email = text(a.get("email"));
        boolean verified = email != null && Boolean.TRUE.equals(a.get("email_verified"));
        return new SocialProfile("GOOGLE", text(a.get("sub")), email, verified,
                text(a.get("name")), text(a.get("given_name")));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static String text(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }
}
