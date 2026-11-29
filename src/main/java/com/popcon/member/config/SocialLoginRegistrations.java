package com.popcon.member.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * [M-09] 소셜 로그인 서비스 등록 정보.
 * 아이디·시크릿이 둘 다 있는 서비스만 켠다. 하나도 없으면 소셜 로그인 자체를 켜지 않는다
 * (Spring Boot 기본 설정은 값이 비면 앱이 뜨지 않아서, 키가 없는 팀원도 앱을 띄울 수 있게 직접 만든다).
 */
@Component
public class SocialLoginRegistrations {

    private static final String REDIRECT_PATH = "/login/oauth2/code/{registrationId}";

    private final List<ClientRegistration> registrations;
    private final boolean forceLogin;

    public SocialLoginRegistrations(
            @Value("${popcon.base-url}") String baseUrl,
            @Value("${popcon.social.force-login:true}") boolean forceLogin,
            @Value("${popcon.social.kakao.client-id:}") String kakaoId,
            @Value("${popcon.social.kakao.client-secret:}") String kakaoSecret,
            @Value("${popcon.social.kakao.scope:profile_nickname,account_email}") String kakaoScope,
            @Value("${popcon.social.naver.client-id:}") String naverId,
            @Value("${popcon.social.naver.client-secret:}") String naverSecret,
            @Value("${popcon.social.google.client-id:}") String googleId,
            @Value("${popcon.social.google.client-secret:}") String googleSecret) {
        String redirectUri = trimSlash(baseUrl) + REDIRECT_PATH;
        List<ClientRegistration> list = new ArrayList<>();
        if (hasText(kakaoId) && hasText(kakaoSecret)) {
            list.add(ClientRegistration.withRegistrationId("kakao")
                    .clientName("카카오")
                    .clientId(kakaoId.trim())
                    .clientSecret(kakaoSecret.trim())
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri(redirectUri)
                    .scope(scopes(kakaoScope))
                    .authorizationUri("https://kauth.kakao.com/oauth/authorize")
                    .tokenUri("https://kauth.kakao.com/oauth/token")
                    .userInfoUri("https://kapi.kakao.com/v2/user/me")
                    .userNameAttributeName("id")
                    .build());
        }
        if (hasText(naverId) && hasText(naverSecret)) {
            list.add(ClientRegistration.withRegistrationId("naver")
                    .clientName("네이버")
                    .clientId(naverId.trim())
                    .clientSecret(naverSecret.trim())
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri(redirectUri)
                    .authorizationUri("https://nid.naver.com/oauth2.0/authorize")
                    .tokenUri("https://nid.naver.com/oauth2.0/token")
                    .userInfoUri("https://openapi.naver.com/v1/nid/me")
                    .userNameAttributeName("response")
                    .build());
        }
        if (hasText(googleId) && hasText(googleSecret)) {
            // openid 범위를 빼서 OIDC가 아닌 일반 OAuth2 흐름으로 받는다 (세 서비스를 같은 방식으로 처리)
            list.add(CommonOAuth2Provider.GOOGLE.getBuilder("google")
                    .clientName("Google")
                    .clientId(googleId.trim())
                    .clientSecret(googleSecret.trim())
                    .redirectUri(redirectUri)
                    .scope("profile", "email")
                    .build());
        }
        this.registrations = List.copyOf(list);
        this.forceLogin = forceLogin;
    }

    /**
     * 소셜 로그인 요청에 붙일 값. force-login이 켜져 있으면 브라우저에 카카오·구글·네이버 로그인이
     * 남아 있어도 매번 로그인(구글은 계정 선택) 화면을 띄운다. 같은 PC를 여러 사람이 쓰는 시연에서
     * 앞사람 계정으로 바로 로그인되는 것을 막는다.
     */
    public Map<String, Object> extraAuthorizationParameters(String registrationId) {
        if (!forceLogin || registrationId == null) {
            return Map.of();
        }
        return switch (registrationId) {
            case "kakao" -> Map.of("prompt", "login");
            case "google" -> Map.of("prompt", "select_account");
            case "naver" -> Map.of("auth_type", "reauthenticate");
            default -> Map.of();
        };
    }

    public List<ClientRegistration> list() {
        return registrations;
    }

    public boolean isEmpty() {
        return registrations.isEmpty();
    }

    /** 화면에 보여 줄 켜진 서비스 (kakao, naver, google) */
    public List<String> enabledIds() {
        return registrations.stream().map(ClientRegistration::getRegistrationId).toList();
    }

    private static String[] scopes(String csv) {
        return Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String trimSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
}
