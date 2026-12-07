package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.mail.domain.MailType;
import com.popcon.mail.service.MailService;
import com.popcon.member.domain.EmailVerification;
import com.popcon.member.domain.Member;
import com.popcon.member.domain.MemberSocial;
import com.popcon.member.mapper.EmailVerificationMapper;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSocialMapper;
import com.popcon.member.security.SessionEpochService;
import com.popcon.member.service.AccountRecoveryService.ResetResult;
import com.popcon.member.service.AccountRecoveryService.TokenStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-03] 아이디 찾기·비밀번호 재설정 */
class AccountRecoveryServiceTest {

    private static final String TOKEN = "b".repeat(64);

    private MemberMapper memberMapper;
    private MemberSocialMapper socialMapper;
    private EmailVerificationMapper verificationMapper;
    private MailService mailService;
    private PasswordEncoder encoder;
    private SessionEpochService sessionEpochs;
    private AccountRecoveryService service;

    @BeforeEach
    void setUp() {
        memberMapper = mock(MemberMapper.class);
        socialMapper = mock(MemberSocialMapper.class);
        verificationMapper = mock(EmailVerificationMapper.class);
        mailService = mock(MailService.class);
        encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenAnswer(inv -> "hash:" + inv.getArgument(0));
        when(socialMapper.findByMemberId(anyLong())).thenReturn(List.of());
        sessionEpochs = mock(SessionEpochService.class);
        service = new AccountRecoveryService(memberMapper, socialMapper, verificationMapper, mailService, encoder,
                sessionEpochs,
                "http://localhost:8080/", "/popspot/index.html");
    }

    // ---------------- 아이디 찾기 ----------------

    @Test
    void 가입한_이메일이면_아이디를_메일로_보낸다() {
        when(memberMapper.findActiveByEmail("user@example.test")).thenReturn(member("hash"));

        service.sendLoginIdMail("  User@Example.test ");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.forClass(Map.class);
        verify(mailService).enqueue(eq(1L), eq("user@example.test"), eq(MailType.FIND_ID), anyString(),
                eq("mail/find-id"), vars.capture());
        assertThat(vars.getValue()).containsEntry("loginId", "popcorn01")
                .containsEntry("link", "http://localhost:8080/popspot/index.html?auth=login");
    }

    @Test
    void 없는_이메일이면_메일을_보내지_않는다() {
        service.sendLoginIdMail("nobody@example.test");

        verify(mailService, never()).enqueue(any(), any(), any(), any(), any(), anyMap());
    }

    @Test
    void 아이디_찾기_메일을_방금_보냈으면_다시_보내지_않는다() {
        when(memberMapper.findActiveByEmail("user@example.test")).thenReturn(member("hash"));
        when(memberMapper.findLatestMailCreatedAt(1L, MailType.FIND_ID))
                .thenReturn(LocalDateTime.now(Policy.ZONE).minusSeconds(5));

        service.sendLoginIdMail("user@example.test");

        verify(mailService, never()).enqueue(any(), any(), any(), any(), any(), anyMap());
    }

    @Test
    void 소셜_전용_회원에게는_소셜_로그인을_안내한다() {
        when(memberMapper.findActiveByEmail("user@example.test")).thenReturn(member(null));
        MemberSocial kakao = new MemberSocial();
        kakao.setProvider("KAKAO");
        when(socialMapper.findByMemberId(1L)).thenReturn(List.of(kakao));

        service.sendLoginIdMail("user@example.test");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.forClass(Map.class);
        verify(mailService).enqueue(eq(1L), anyString(), eq(MailType.FIND_ID), anyString(), anyString(), vars.capture());
        assertThat((String) vars.getValue().get("guide")).contains("카카오 계정으로 가입한 회원");
    }

    // ---------------- 재설정 메일 ----------------

    @Test
    void 아이디와_이메일이_맞으면_30분짜리_재설정_링크를_보낸다() {
        when(memberMapper.findByLoginId("popcorn01")).thenReturn(member("hash"));

        service.sendPasswordResetMail("popcorn01", "USER@example.test");

        ArgumentCaptor<EmailVerification> saved = ArgumentCaptor.forClass(EmailVerification.class);
        verify(verificationMapper).expireUnused(eq(1L), eq(EmailVerification.RESET), any());
        verify(verificationMapper).insert(saved.capture());
        EmailVerification v = saved.getValue();
        assertThat(v.getPurpose()).isEqualTo(EmailVerification.RESET);
        assertThat(v.getToken()).matches("^[0-9a-f]{64}$");
        LocalDateTime expected = LocalDateTime.now(Policy.ZONE).plusMinutes(Policy.EMAIL_TOKEN_MINUTES);
        assertThat(v.getExpiresAt()).isBetween(expected.minusSeconds(5), expected.plusSeconds(5));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.forClass(Map.class);
        verify(mailService).enqueue(eq(1L), eq("user@example.test"), eq(MailType.PASSWORD_RESET), anyString(),
                eq("mail/password-reset"), vars.capture());
        assertThat(vars.getValue().get("link"))
                .isEqualTo("http://localhost:8080/popspot/index.html?resetToken=" + v.getToken());
    }

    @Test
    void 이메일이_다르면_재설정_메일을_보내지_않는다() {
        when(memberMapper.findByLoginId("popcorn01")).thenReturn(member("hash"));

        service.sendPasswordResetMail("popcorn01", "other@example.test");

        verify(verificationMapper, never()).insert(any());
        verify(mailService, never()).enqueue(any(), any(), any(), any(), any(), anyMap());
    }

    @Test
    void 소셜_전용_회원은_재설정_메일을_받지_않는다() {
        when(memberMapper.findByLoginId("popcorn01")).thenReturn(member(null));

        service.sendPasswordResetMail("popcorn01", "user@example.test");

        verify(verificationMapper, never()).insert(any());
    }

    @Test
    void 재설정_메일을_방금_보냈으면_다시_보내지_않는다() {
        when(memberMapper.findByLoginId("popcorn01")).thenReturn(member("hash"));
        when(verificationMapper.findLatestCreatedAt(1L, EmailVerification.RESET))
                .thenReturn(LocalDateTime.now(Policy.ZONE).minusSeconds(3));

        service.sendPasswordResetMail("popcorn01", "user@example.test");

        verify(verificationMapper, never()).insert(any());
    }

    // ---------------- 링크로 바꾸기 ----------------

    @Test
    void 유효한_링크면_비밀번호를_바꾸고_토큰을_쓴다() {
        when(verificationMapper.findByToken(TOKEN)).thenReturn(token(EmailVerification.RESET, null, 10));
        when(memberMapper.findById(1L)).thenReturn(member("old"));
        when(verificationMapper.markUsed(eq(9L), any())).thenReturn(1);
        when(memberMapper.updatePassword(1L, "hash:newPass12!")).thenReturn(1);

        assertThat(service.resetPassword(TOKEN, "newPass12!")).isEqualTo(ResetResult.DONE);
        verify(memberMapper).updatePassword(1L, "hash:newPass12!");
        // 바꾸기 전에 로그인해 둔 세션을 끊는다
        verify(sessionEpochs).revokeAfterCommit(1L);
    }

    @Test
    void 이미_쓴_링크면_다시_쓸_수_없다() {
        when(verificationMapper.findByToken(TOKEN)).thenReturn(token(EmailVerification.RESET, LocalDateTime.now(), 10));
        when(memberMapper.findById(1L)).thenReturn(member("old"));

        assertThat(service.resetPassword(TOKEN, "newPass12!")).isEqualTo(ResetResult.INVALID);
        verify(memberMapper, never()).updatePassword(anyLong(), anyString());
        verify(sessionEpochs, never()).revokeAfterCommit(any());
    }

    @Test
    void 동시에_같은_링크를_쓰면_한쪽만_바뀐다() {
        when(verificationMapper.findByToken(TOKEN)).thenReturn(token(EmailVerification.RESET, null, 10));
        when(memberMapper.findById(1L)).thenReturn(member("old"));
        when(verificationMapper.markUsed(eq(9L), any())).thenReturn(0);

        assertThat(service.resetPassword(TOKEN, "newPass12!")).isEqualTo(ResetResult.INVALID);
        verify(memberMapper, never()).updatePassword(anyLong(), anyString());
    }

    @Test
    void 만료된_링크는_EXPIRED() {
        when(verificationMapper.findByToken(TOKEN)).thenReturn(token(EmailVerification.RESET, null, -1));
        when(memberMapper.findById(1L)).thenReturn(member("old"));

        assertThat(service.resetPassword(TOKEN, "newPass12!")).isEqualTo(ResetResult.EXPIRED);
        assertThat(service.checkResetToken(TOKEN)).isEqualTo(TokenStatus.EXPIRED);
    }

    @Test
    void 가입_인증_토큰으로는_비밀번호를_바꿀_수_없다() {
        when(verificationMapper.findByToken(TOKEN)).thenReturn(token(EmailVerification.SIGNUP, null, 10));

        assertThat(service.resetPassword(TOKEN, "newPass12!")).isEqualTo(ResetResult.INVALID);
        assertThat(service.checkResetToken(TOKEN)).isEqualTo(TokenStatus.INVALID);
    }

    @Test
    void 약한_비밀번호는_거절한다() {
        assertThat(service.resetPassword(TOKEN, "abcdefgh")).isEqualTo(ResetResult.WEAK_PASSWORD);
        verify(verificationMapper, never()).markUsed(anyLong(), any());
    }

    @Test
    void 비밀번호가_72바이트를_넘으면_해시를_만들기_전에_거절한다() {
        assertThat(service.resetPassword(TOKEN, "가".repeat(24) + "1!")).isEqualTo(ResetResult.WEAK_PASSWORD);
        verify(verificationMapper, never()).markUsed(anyLong(), any());
        verify(encoder, never()).encode(anyString());
    }

    @Test
    void 링크_확인은_토큰을_쓰지_않는다() {
        when(verificationMapper.findByToken(TOKEN)).thenReturn(token(EmailVerification.RESET, null, 10));
        when(memberMapper.findById(1L)).thenReturn(member("old"));

        assertThat(service.checkResetToken(TOKEN)).isEqualTo(TokenStatus.VALID);
        verify(verificationMapper, never()).markUsed(anyLong(), any());
    }

    private static Member member(String passwordHash) {
        Member m = new Member();
        m.setMemberId(1L);
        m.setLoginId("popcorn01");
        m.setPassword(passwordHash);
        m.setNickname("팝콘");
        m.setEmail("user@example.test");
        m.setStatus("ACTIVE");
        return m;
    }

    private static EmailVerification token(String purpose, LocalDateTime usedAt, int expiresInMinutes) {
        EmailVerification v = new EmailVerification();
        v.setVerificationId(9L);
        v.setMemberId(1L);
        v.setToken(TOKEN);
        v.setPurpose(purpose);
        v.setUsedAt(usedAt);
        v.setExpiresAt(LocalDateTime.now(Policy.ZONE).plusMinutes(expiresInMinutes));
        return v;
    }
}
