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
    /**
     * [M-05] 내 정보에서 시작한 소셜 계정 연결의 결과. 연결은 로그인이 아니므로 성공해도 인증 실패 경로로 돌려보내
     * 지금 로그인 상태(세션)를 바꾸지 않는다. description: 연결 성공이면 provider, 실패면 사용자에게 보여 줄 문구
     */
    public static final String LINKED_RESULT = "social_link_done";
    public static final String LINK_REJECTED = "social_link_rejected";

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
        if (mode == Mode.LINK) {
            link(profile);
        }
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

    /** [M-05] 연결만 하고 로그인 처리는 하지 않는다 (항상 예외로 끝나 실패 처리기가 내 정보 화면으로 돌려보낸다) */
    private void link(SocialProfile profile) {
        Long memberId = socialSession.takeLinkMemberId();
        if (memberId == null) {
            throw new OAuth2AuthenticationException(new OAuth2Error(LINK_REJECTED,
                    "연결하는 동안 로그인 상태가 바뀌었어요. 다시 로그인한 뒤 시도해 주세요.", null));
        }
        try {
            socialLoginService.link(memberId, profile);
        } catch (SocialLoginException e) {
            throw new OAuth2AuthenticationException(new OAuth2Error(LINK_REJECTED, e.getMessage(), null));
        }
        throw new OAuth2AuthenticationException(new OAuth2Error(LINKED_RESULT, profile.provider(), null));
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
