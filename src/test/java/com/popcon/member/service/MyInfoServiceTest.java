package com.popcon.member.service;

import com.popcon.member.domain.EmailVerification;
import com.popcon.member.domain.Member;
import com.popcon.member.dto.MyInfoDtos.EmailChange;
import com.popcon.member.dto.MyInfoDtos.PasswordChange;
import com.popcon.member.dto.MyInfoDtos.ProfileUpdate;
import com.popcon.member.dto.MyInfoDtos.Withdrawal;
import com.popcon.member.mapper.EmailVerificationMapper;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSocialMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-05] 내 정보·비밀번호 변경·탈퇴 */
class MyInfoServiceTest {

    private MemberMapper memberMapper;
    private MemberSocialMapper socialMapper;
    private EmailVerificationMapper verificationMapper;
    private EmailVerificationService verificationService;
    private PasswordEncoder encoder;
    private MyInfoService service;
    private Member member;

    @BeforeEach
    void setUp() {
        memberMapper = mock(MemberMapper.class);
        socialMapper = mock(MemberSocialMapper.class);
        verificationMapper = mock(EmailVerificationMapper.class);
        verificationService = mock(EmailVerificationService.class);
        encoder = mock(PasswordEncoder.class);
        when(encoder.matches(anyString(), anyString()))
                .thenAnswer(inv -> ("hash:" + inv.getArgument(0)).equals(inv.getArgument(1)));
        when(encoder.encode(anyString())).thenAnswer(inv -> "hash:" + inv.getArgument(0));
        when(socialMapper.findByMemberId(anyLong())).thenReturn(List.of());
        service = new MyInfoService(memberMapper, socialMapper, verificationMapper, verificationService, encoder);

        member = new Member();
        member.setMemberId(1L);
        member.setLoginId("popcorn01");
        member.setPassword("hash:current1!");
        member.setNickname("팝콘");
        member.setEmail("old@example.test");
        member.setEmailVerified(true);
        member.setPhone("01012345678");
        member.setRole("ROLE_USER");
        member.setStatus("ACTIVE");
        when(memberMapper.findById(1L)).thenReturn(member);
    }

    @Test
    void 내_정보에는_비밀번호_여부만_담고_해시는_내보내지_않는다() {
        var profile = service.profile(1L);

        assertThat(profile.hasPassword()).isTrue();
        assertThat(profile.toString()).doesNotContain("hash:");
    }

    @Test
    void 닉네임과_휴대폰을_바꾼다_휴대폰은_숫자만_저장한다() {
        when(memberMapper.updateProfile(1L, "새닉네임", "01098765432", true)).thenReturn(1);

        service.updateProfile(1L, new ProfileUpdate(" 새닉네임 ", "010-9876-5432", true));

        verify(memberMapper).updateProfile(1L, "새닉네임", "01098765432", true);
    }

    @Test
    void 잘못된_휴대폰_번호는_거절한다() {
        assertThatThrownBy(() -> service.updateProfile(1L, new ProfileUpdate(null, "02-123-4567", null)))
                .isInstanceOf(MyAccountException.class)
                .extracting("field").isEqualTo("phone");
        verify(memberMapper, never()).updateProfile(anyLong(), anyString(), anyString(), anyBoolean());
    }

    @Test
    void 정지_회원은_정보를_바꿀_수_없다() {
        member.setStatus("SUSPENDED");

        assertThatThrownBy(() -> service.updateProfile(1L, new ProfileUpdate("a", null, null)))
                .isInstanceOf(MyAccountException.class)
                .extracting("status").isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void 이메일을_바꾸면_미인증으로_돌리고_새_주소로_인증_메일을_보낸다() {
        when(memberMapper.updateEmail(1L, "new@example.test")).thenReturn(1);

        service.changeEmail(1L, new EmailChange(" New@Example.test ", "current1!"));

        verify(memberMapper).updateEmail(1L, "new@example.test");
        verify(verificationService).issueEmailChangeVerification(
                org.mockito.ArgumentMatchers.argThat(m -> "new@example.test".equals(m.getEmail()) && !m.isEmailVerified()));
    }

    @Test
    void 이메일_변경은_현재_비밀번호가_맞아야_한다() {
        assertThatThrownBy(() -> service.changeEmail(1L, new EmailChange("new@example.test", "wrong")))
                .isInstanceOf(MyAccountException.class)
                .extracting("field").isEqualTo("currentPassword");
        verify(memberMapper, never()).updateEmail(anyLong(), anyString());
    }

    @Test
    void 이미_쓰는_이메일이면_거절한다() {
        when(memberMapper.updateEmail(1L, "dup@example.test")).thenThrow(new DuplicateKeyException("dup"));

        assertThatThrownBy(() -> service.changeEmail(1L, new EmailChange("dup@example.test", "current1!")))
                .isInstanceOf(MyAccountException.class)
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);
        verify(verificationService, never()).issueEmailChangeVerification(any());
    }

    @Test
    void 비밀번호를_바꾸면_남은_재설정_링크를_무효로_한다() {
        when(memberMapper.updatePassword(1L, "hash:newPass12!")).thenReturn(1);

        service.changePassword(1L, new PasswordChange("current1!", "newPass12!", "newPass12!"));

        verify(memberMapper).updatePassword(1L, "hash:newPass12!");
        verify(verificationMapper).expireUnused(eq(1L), eq(EmailVerification.RESET), any());
    }

    @Test
    void 새_비밀번호가_규칙에_맞지_않으면_거절한다() {
        assertThatThrownBy(() -> service.changePassword(1L, new PasswordChange("current1!", "short", "short")))
                .isInstanceOf(MyAccountException.class)
                .extracting("field").isEqualTo("newPassword");
    }

    @Test
    void 소셜_전용_회원은_비밀번호를_바꿀_수_없다() {
        member.setPassword(null);

        assertThatThrownBy(() -> service.changePassword(1L, new PasswordChange(null, "newPass12!", "newPass12!")))
                .isInstanceOf(MyAccountException.class);
        verify(memberMapper, never()).updatePassword(anyLong(), anyString());
    }

    @Test
    void 관람_예정_티켓이_있으면_탈퇴할_수_없다() {
        when(memberMapper.countUpcomingTickets(eq(1L), any())).thenReturn(2);

        assertThatThrownBy(() -> service.withdraw(1L, new Withdrawal("current1!", null)))
                .isInstanceOf(MyAccountException.class)
                .hasMessageContaining("2장");
        verify(memberMapper, never()).updateWithdrawn(anyLong(), anyString(), any());
    }

    @Test
    void 받는_중인_양도가_있으면_탈퇴할_수_없다() {
        when(memberMapper.countActiveIncomingTransfers(1L)).thenReturn(1);

        assertThatThrownBy(() -> service.withdraw(1L, new Withdrawal("current1!", null)))
                .isInstanceOf(MyAccountException.class);
        verify(memberMapper, never()).updateWithdrawn(anyLong(), anyString(), any());
    }

    @Test
    void 탈퇴하면_개인정보를_지우고_소셜_연결과_링크를_정리한다() {
        when(memberMapper.updateWithdrawn(eq(1L), eq(MyInfoService.WITHDRAWN_NICKNAME), any())).thenReturn(1);

        service.withdraw(1L, new Withdrawal("current1!", null));

        verify(memberMapper).updateWithdrawn(eq(1L), eq(MyInfoService.WITHDRAWN_NICKNAME), any());
        verify(socialMapper).deleteByMemberId(1L);
        verify(verificationMapper).expireUnused(eq(1L), eq(EmailVerification.SIGNUP), any());
        verify(verificationMapper).expireUnused(eq(1L), eq(EmailVerification.RESET), any());
    }

    @Test
    void 탈퇴는_현재_비밀번호가_맞아야_한다() {
        assertThatThrownBy(() -> service.withdraw(1L, new Withdrawal("wrong", null)))
                .isInstanceOf(MyAccountException.class);
        verify(memberMapper, never()).updateWithdrawn(anyLong(), anyString(), any());
    }

    @Test
    void 소셜_전용_회원은_확인_문구로_탈퇴한다() {
        member.setPassword(null);
        when(memberMapper.updateWithdrawn(eq(1L), anyString(), any())).thenReturn(1);

        assertThatThrownBy(() -> service.withdraw(1L, new Withdrawal(null, "탈퇴")))
                .isInstanceOf(MyAccountException.class);
        service.withdraw(1L, new Withdrawal(null, MyInfoService.WITHDRAW_CONFIRM_TEXT));

        verify(memberMapper).updateWithdrawn(eq(1L), anyString(), any());
    }

    @Test
    void 관리자는_탈퇴할_수_없다() {
        member.setRole("ROLE_ADMIN");

        assertThatThrownBy(() -> service.withdraw(1L, new Withdrawal("current1!", null)))
                .isInstanceOf(MyAccountException.class)
                .extracting("status").isEqualTo(HttpStatus.FORBIDDEN);
    }
}
