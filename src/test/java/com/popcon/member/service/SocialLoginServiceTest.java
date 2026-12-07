package com.popcon.member.service;

import com.popcon.member.domain.EmailVerification;
import com.popcon.member.domain.Member;
import com.popcon.member.domain.MemberSocial;
import com.popcon.member.mapper.EmailVerificationMapper;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSocialMapper;
import com.popcon.member.security.SocialProfile;
import com.popcon.member.service.SocialLoginService.SocialLoginException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-09] 소셜 로그인·가입 */
class SocialLoginServiceTest {

    private MemberMapper memberMapper;
    private MemberSocialMapper socialMapper;
    private EmailVerificationMapper verificationMapper;
    private EmailVerificationService verificationService;
    private SocialLoginService service;

    @BeforeEach
    void setUp() {
        memberMapper = mock(MemberMapper.class);
        socialMapper = mock(MemberSocialMapper.class);
        verificationMapper = mock(EmailVerificationMapper.class);
        verificationService = mock(EmailVerificationService.class);
        service = new SocialLoginService(memberMapper, socialMapper, verificationMapper, verificationService);
        // 가입 시 AUTO_INCREMENT 흉내
        doAnswer(inv -> {
            inserted = inv.getArgument(0);
            inserted.setMemberId(100L);
            return 1;
        }).when(memberMapper).insertSocial(any());
        when(memberMapper.findById(100L)).thenAnswer(inv -> inserted);
    }

    private Member inserted;

    @Test
    void 이미_연결된_소셜_계정이면_그_회원으로_로그인한다() {
        MemberSocial linked = new MemberSocial();
        linked.setSocialId(5L);
        linked.setMemberId(7L);
        when(socialMapper.findByProviderUser("KAKAO", "111")).thenReturn(linked);
        Member existing = member(7L, "ACTIVE");
        when(memberMapper.findById(7L)).thenReturn(existing);

        Member result = service.loginOrSignup(profile("KAKAO", "111", "a@b.com", true));

        assertThat(result).isSameAs(existing);
        verify(memberMapper, never()).insertSocial(any());
        verify(socialMapper).updateLastLogin(eq(5L), eq("a@b.com"), any());
    }

    @Test
    void 탈퇴한_회원의_소셜_계정이면_거절한다() {
        MemberSocial linked = new MemberSocial();
        linked.setMemberId(7L);
        when(socialMapper.findByProviderUser("KAKAO", "111")).thenReturn(linked);
        when(memberMapper.findById(7L)).thenReturn(member(7L, "WITHDRAWN"));

        assertThatThrownBy(() -> service.loginOrSignup(profile("KAKAO", "111", null, false)))
                .isInstanceOf(SocialLoginException.class);
    }

    @Test
    void 처음이면_회원과_연결을_만들고_인증된_이메일은_바로_인증_처리한다() {
        Member result = service.loginOrSignup(profile("GOOGLE", "g-1", "Park@Gmail.com", true));

        ArgumentCaptor<Member> saved = ArgumentCaptor.forClass(Member.class);
        verify(memberMapper).insertSocial(saved.capture());
        assertThat(saved.getValue().getLoginId()).matches("google[a-z0-9]{8}");
        assertThat(saved.getValue().getEmail()).isEqualTo("park@gmail.com");
        assertThat(saved.getValue().isEmailVerified()).isTrue();
        // 약관 동의는 추가 정보 화면에서 받는다
        assertThat(saved.getValue().getTermsAgreedAt()).isNull();
        assertThat(SocialLoginService.isProfileRequired(result)).isTrue();

        ArgumentCaptor<MemberSocial> social = ArgumentCaptor.forClass(MemberSocial.class);
        verify(socialMapper).insert(social.capture());
        assertThat(social.getValue().getMemberId()).isEqualTo(100L);
        assertThat(social.getValue().getProvider()).isEqualTo("GOOGLE");
        verify(verificationService, never()).issueSignupVerification(any());
        assertThat(result.getMemberId()).isEqualTo(100L);
    }

    @Test
    void 인증되지_않은_이메일이면_인증_메일을_보낸다() {
        service.loginOrSignup(profile("NAVER", "n-1", "lee@naver.com", false));

        verify(verificationService).issueSignupVerification(any(Member.class));
    }

    @Test
    void 같은_이메일의_회원이_있으면_자동으로_합치지_않고_거절한다() {
        when(memberMapper.existsByEmail("dup@b.com")).thenReturn(true);

        assertThatThrownBy(() -> service.loginOrSignup(profile("KAKAO", "222", "dup@b.com", true)))
                .isInstanceOf(SocialLoginException.class)
                .hasMessageContaining("이미 가입된 이메일");
        verify(memberMapper, never()).insertSocial(any());
    }

    @Test
    void 닉네임이_없으면_기본_닉네임을_만든다() {
        service.loginOrSignup(new SocialProfile("KAKAO", "333", null, false, null, null));

        ArgumentCaptor<Member> saved = ArgumentCaptor.forClass(Member.class);
        verify(memberMapper).insertSocial(saved.capture());
        assertThat(saved.getValue().getNickname()).startsWith("팝콘회원");
        assertThat(saved.getValue().getEmail()).isNull();
    }

    @Test
    void 자동_아이디가_겹치면_다른_아이디로_다시_만든다() {
        when(memberMapper.existsByLoginId(anyString())).thenReturn(true, false);

        service.loginOrSignup(profile("NAVER", "n-2", null, false));

        verify(memberMapper, org.mockito.Mockito.times(2)).existsByLoginId(anyString());
        verify(memberMapper).insertSocial(any());
    }

    @Test
    void 추가_정보를_저장하면_약관_동의와_필수_항목이_채워진다() {
        Member social = socialMember(null, false);
        when(memberMapper.findById(7L)).thenReturn(social);
        when(memberMapper.updateSocialProfile(any())).thenReturn(1);

        service.completeProfile(7L, form("New@Mail.com"));

        ArgumentCaptor<Member> saved = ArgumentCaptor.forClass(Member.class);
        verify(memberMapper).updateSocialProfile(saved.capture());
        Member m = saved.getValue();
        assertThat(m.getEmail()).isEqualTo("new@mail.com");
        assertThat(m.isEmailVerified()).isFalse();
        assertThat(m.getPhone()).isEqualTo("01012345678");
        assertThat(m.getTermsAgreedAt()).isNotNull();
        assertThat(SocialLoginService.isProfileRequired(m)).isFalse();
        verify(verificationService).issueSignupVerification(m);
    }

    @Test
    void 이메일을_새로_받으면_이전_주소로_보낸_가입_인증_링크를_먼저_만료시킨다() {
        Member social = socialMember("old@mail.com", false);
        when(memberMapper.findById(7L)).thenReturn(social);
        when(memberMapper.updateSocialProfile(any())).thenReturn(1);

        service.completeProfile(7L, form("new@mail.com"));

        InOrder order = inOrder(verificationMapper, verificationService);
        order.verify(verificationMapper).expireUnused(eq(7L), eq(EmailVerification.SIGNUP), any());
        order.verify(verificationService).issueSignupVerification(social);
    }

    @Test
    void 정지된_회원은_추가_정보를_바꿀_수_없다() {
        Member suspended = socialMember(null, false);
        suspended.setStatus("SUSPENDED");
        when(memberMapper.findById(7L)).thenReturn(suspended);

        assertThatThrownBy(() -> service.completeProfile(7L, form("new@mail.com")))
                .isInstanceOf(SocialLoginException.class);
        verify(memberMapper, never()).updateSocialProfile(any());
        verify(verificationService, never()).issueSignupVerification(any());
    }

    @Test
    void 소셜에서_인증된_이메일은_바꾸지_않고_인증_메일도_보내지_않는다() {
        Member social = socialMember("park@gmail.com", true);
        when(memberMapper.findById(7L)).thenReturn(social);
        when(memberMapper.updateSocialProfile(any())).thenReturn(1);

        service.completeProfile(7L, form("other@mail.com"));

        assertThat(social.getEmail()).isEqualTo("park@gmail.com");
        assertThat(social.isEmailVerified()).isTrue();
        verify(verificationService, never()).issueSignupVerification(any());
        verify(verificationMapper, never()).expireUnused(any(), any(), any());
    }

    @Test
    void 다른_회원이_쓰는_이메일이면_저장하지_않는다() {
        when(memberMapper.findById(7L)).thenReturn(socialMember(null, false));
        when(memberMapper.existsByEmail("dup@mail.com")).thenReturn(true);

        assertThatThrownBy(() -> service.completeProfile(7L, form("dup@mail.com")))
                .isInstanceOf(MemberService.DuplicateMemberException.class);
        verify(memberMapper, never()).updateSocialProfile(any());
    }

    @Test
    void 일반_가입_회원이나_이미_입력한_회원은_대상이_아니다() {
        Member normal = socialMember("a@b.com", true);
        normal.setPassword("bcrypt-hash");
        when(memberMapper.findById(7L)).thenReturn(normal);

        assertThatThrownBy(() -> service.completeProfile(7L, form("a@b.com")))
                .isInstanceOf(SocialLoginException.class);
        verify(memberMapper, never()).updateSocialProfile(any());
    }

    private static Member socialMember(String email, boolean verified) {
        Member m = member(7L, "ACTIVE");
        m.setLoginId("kakaoabcd1234");
        m.setNickname("닉");
        m.setEmail(email);
        m.setEmailVerified(verified);
        return m;
    }

    private static com.popcon.member.dto.SocialProfileForm form(String email) {
        var f = new com.popcon.member.dto.SocialProfileForm();
        f.setName("김팝콘");
        f.setNickname("팝콘러버");
        f.setEmail(email);
        f.setPhone("010-1234-5678");
        f.setBirthDate(java.time.LocalDate.of(2000, 1, 1));
        f.setGender("F");
        f.setAgreeAge(true);
        f.setAgreeTerms(true);
        f.setAgreePrivacy(true);
        f.setAgreeIdentity(true);
        return f;
    }

    private static SocialProfile profile(String provider, String id, String email, boolean verified) {
        return new SocialProfile(provider, id, email, verified, "이름", "닉네임");
    }

    private static Member member(long id, String status) {
        Member m = new Member();
        m.setMemberId(id);
        m.setStatus(status);
        m.setRole("ROLE_USER");
        return m;
    }
}
