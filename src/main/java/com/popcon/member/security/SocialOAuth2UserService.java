package com.popcon.member.security;

import com.popcon.member.domain.Member;
import com.popcon.member.security.SocialLoginSession.Mode;
import com.popcon.member.security.SocialLoginSession.PendingType;
import com.popcon.member.service.SocialLoginService;
import com.popcon.member.service.SocialLoginService.SocialLoginException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;

/**
 * [M-09] 소셜 서비스에서 사용자 정보를 받아 우리 회원으로 로그인시킨다.
 * 세션에는 폼 로그인과 같은 LoginMember를 담는다.
 * <p>
 * 가입·로그인 구분: "회원가입"에서 눌렀는데 이미 가입된 계정이거나, "로그인"에서 눌렀는데 가입 안 된 계정이면
 * 바로 처리하지 않고 세션에 대기시킨 뒤 화면이 사용자에게 묻는다 (SocialLoginSession, AuthApiController).
 */
@Component
public class SocialOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    /** 실패 처리기가 "사용자에게 물어보기"로 알아보는 오류 코드 */
    public static final String PENDING_ERROR = "social_login_pending";
    public static final String REJECTED_ERROR = "social_login_rejected";

    private final OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate = new DefaultOAuth2UserService();
    private final SocialLoginService socialLoginService;
    private final SocialLoginSession socialSession;

    public SocialOAuth2UserService(SocialLoginService socialLoginService, SocialLoginSession socialSession) {
        this.socialLoginService = socialLoginService;
        this.socialSession = socialSession;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) throws OAuth2AuthenticationException {
        OAuth2User user = delegate.loadUser(request);
        SocialProfile profile = SocialProfile.from(request.getClientRegistration().getRegistrationId(),
                user.getAttributes());

        Mode mode = socialSession.takeMode();
        if (mode != null) {
            boolean linked = socialLoginService.isLinked(profile);
            if (mode == Mode.SIGNUP && linked) {
                askUser(PendingType.ALREADY_REGISTERED, profile);
            }
            if (mode == Mode.LOGIN && !linked) {
                askUser(PendingType.NOT_REGISTERED, profile);
            }
        }

        try {
            return new LoginMember(loginOrSignup(socialLoginService, profile), profile.provider());
        } catch (SocialLoginException e) {
            throw new OAuth2AuthenticationException(new OAuth2Error(REJECTED_ERROR, e.getMessage(), null));
        }
    }

    private void askUser(PendingType type, SocialProfile profile) {
        socialSession.savePending(type, profile);
        throw new OAuth2AuthenticationException(new OAuth2Error(PENDING_ERROR, type.name(), null));
    }

    /** 같은 소셜 계정으로 동시에 두 번 들어오면 한쪽은 UNIQUE 키에 걸린다. 그때는 먼저 만든 회원으로 로그인 */
    public static Member loginOrSignup(SocialLoginService service, SocialProfile profile) {
        try {
            return service.loginOrSignup(profile);
        } catch (DuplicateKeyException e) {
            return service.loginOrSignup(profile);
        }
    }
}
