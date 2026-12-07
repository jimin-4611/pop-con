package com.popcon.member.service;

import com.popcon.member.domain.Member;
import com.popcon.member.domain.MemberSocial;
import com.popcon.member.mapper.EmailVerificationMapper;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSocialMapper;
import com.popcon.member.security.SocialProfile;
import com.popcon.member.service.SocialLoginService.LinkResult;
import com.popcon.member.service.SocialLoginService.SocialLoginException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-05][M-09] 내 정보에서 소셜 계정 연결·해제 */
class SocialLinkServiceTest {

    private MemberMapper memberMapper;
    private MemberSocialMapper socialMapper;
    private SocialLoginService service;
    private Member member;

    @BeforeEach
    void setUp() {
        memberMapper = mock(MemberMapper.class);
        socialMapper = mock(MemberSocialMapper.class);
        service = new SocialLoginService(memberMapper, socialMapper, mock(EmailVerificationMapper.class),
                mock(EmailVerificationService.class));
        member = new Member();
        member.setMemberId(1L);
        member.setPassword("hash");
        member.setStatus("ACTIVE");
        when(memberMapper.findById(1L)).thenReturn(member);
        when(socialMapper.findByMemberId(1L)).thenReturn(List.of());
    }

    @Test
    void 로그인한_회원에게_소셜_계정을_연결한다_회원_이메일은_바꾸지_않는다() {
        assertThat(service.link(1L, kakao("k-1"))).isEqualTo(LinkResult.LINKED);

        ArgumentCaptor<MemberSocial> saved = ArgumentCaptor.forClass(MemberSocial.class);
        verify(socialMapper).insert(saved.capture());
        assertThat(saved.getValue().getMemberId()).isEqualTo(1L);
        assertThat(saved.getValue().getProvider()).isEqualTo("KAKAO");
        assertThat(saved.getValue().getProviderEmail()).isEqualTo("k@example.test");
        verify(memberMapper, never()).updateEmail(anyLong(), anyString());
    }

    @Test
    void 다른_회원에_연결된_소셜_계정은_가져올_수_없다() {
        when(socialMapper.findByProviderUser("KAKAO", "k-1")).thenReturn(social(2L, "KAKAO"));

        assertThatThrownBy(() -> service.link(1L, kakao("k-1")))
                .isInstanceOf(SocialLoginException.class)
                .hasMessageContaining("다른 팝콘 계정");
        verify(socialMapper, never()).insert(any());
    }

    @Test
    void 이미_내_계정에_연결돼_있으면_그대로_둔다() {
        when(socialMapper.findByProviderUser("KAKAO", "k-1")).thenReturn(social(1L, "KAKAO"));

        assertThat(service.link(1L, kakao("k-1"))).isEqualTo(LinkResult.ALREADY_LINKED);
        verify(socialMapper, never()).insert(any());
    }

    @Test
    void 같은_서비스의_다른_계정이_이미_연결돼_있으면_거절한다() {
        when(socialMapper.findByMemberId(1L)).thenReturn(List.of(social(1L, "KAKAO")));

        assertThatThrownBy(() -> service.link(1L, kakao("k-2")))
                .isInstanceOf(SocialLoginException.class);
        verify(socialMapper, never()).insert(any());
    }

    @Test
    void 동시에_연결하다_UNIQUE에_걸리면_사용자_문구로_바꾼다() {
        doThrow(new DuplicateKeyException("dup")).when(socialMapper).insert(any());

        assertThatThrownBy(() -> service.link(1L, kakao("k-1")))
                .isInstanceOf(SocialLoginException.class);
    }

    @Test
    void 정지_회원은_연결할_수_없다() {
        member.setStatus("SUSPENDED");

        assertThatThrownBy(() -> service.link(1L, kakao("k-1")))
                .isInstanceOf(SocialLoginException.class);
    }

    @Test
    void 비밀번호가_있으면_마지막_소셜_연결도_끊을_수_있다() {
        when(socialMapper.findByMemberId(1L)).thenReturn(List.of(social(1L, "KAKAO")));

        service.unlink(1L, "KAKAO");

        verify(socialMapper).deleteByMemberAndProvider(1L, "KAKAO");
    }

    @Test
    void 소셜_전용_회원의_마지막_연결은_끊을_수_없다() {
        member.setPassword(null);
        when(socialMapper.findByMemberId(1L)).thenReturn(List.of(social(1L, "KAKAO")));

        assertThatThrownBy(() -> service.unlink(1L, "KAKAO"))
                .isInstanceOf(SocialLoginException.class)
                .hasMessageContaining("로그인할 방법");
        verify(socialMapper, never()).deleteByMemberAndProvider(anyLong(), anyString());
    }

    @Test
    void 소셜_전용_회원도_다른_연결이_남으면_끊을_수_있다() {
        member.setPassword(null);
        when(socialMapper.findByMemberId(1L)).thenReturn(List.of(social(1L, "KAKAO"), social(1L, "NAVER")));

        service.unlink(1L, "NAVER");

        verify(socialMapper).deleteByMemberAndProvider(1L, "NAVER");
    }

    @Test
    void 연결되지_않은_서비스는_끊을_수_없다() {
        assertThatThrownBy(() -> service.unlink(1L, "GOOGLE"))
                .isInstanceOf(SocialLoginException.class);
    }

    private static SocialProfile kakao(String id) {
        return new SocialProfile("KAKAO", id, "K@example.test", true, "홍길동", "길동");
    }

    private static MemberSocial social(Long memberId, String provider) {
        MemberSocial s = new MemberSocial();
        s.setSocialId(memberId * 10);
        s.setMemberId(memberId);
        s.setProvider(provider);
        return s;
    }
}
