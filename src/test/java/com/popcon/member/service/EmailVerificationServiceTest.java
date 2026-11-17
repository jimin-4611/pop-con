package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.mail.domain.MailType;
import com.popcon.mail.service.MailService;
import com.popcon.member.domain.EmailVerification;
import com.popcon.member.domain.Member;
import com.popcon.member.mapper.EmailVerificationMapper;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.service.EmailVerificationService.ResendResult;
import com.popcon.member.service.EmailVerificationService.VerifyResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-10] 이메일 인증 서비스 단위 테스트 */
class EmailVerificationServiceTest {

    private static final String TOKEN = "a".repeat(64);

    private EmailVerificationMapper verificationMapper;
    private MemberMapper memberMapper;
    private MailService mailService;
    private EmailVerificationService service;

    @BeforeEach
    void setUp() {
        verificationMapper = mock(EmailVerificationMapper.class);
        memberMapper = mock(MemberMapper.class);
        mailService = mock(MailService.class);
        service = new EmailVerificationService(verificationMapper, memberMapper, mailService, "http://localhost:8080/", true);
    }

    @Test
    void 가입_인증_메일은_64자_토큰과_30분_만료로_발급된다() {
        Member member = member(false);
        service.issueSignupVerification(member);

        ArgumentCaptor<EmailVerification> saved = ArgumentCaptor.forClass(EmailVerification.class);
        verify(verificationMapper).insert(saved.capture());
        EmailVerification v = saved.getValue();
        assertThat(v.getToken()).matches("^[0-9a-f]{64}$");
        assertThat(v.getPurpose()).isEqualTo(EmailVerification.SIGNUP);
        LocalDateTime expected = LocalDateTime.now(Policy.ZONE).plusMinutes(Policy.EMAIL_TOKEN_MINUTES);
        assertThat(v.getExpiresAt()).isBetween(expected.minusSeconds(5), expected.plusSeconds(5));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.forClass(Map.class);
        verify(mailService).enqueue(eq(1L), eq("user@example.test"), eq(MailType.SIGNUP_VERIFY), anyString(),
                eq("mail/signup-verify"), vars.capture());
        assertThat(vars.getValue().get("link")).isEqualTo("http://localhost:8080/verify-email?token=" + v.getToken());
    }

    @Test
    void 유효한_토큰이면_인증된다() {
        when(verificationMapper.findByToken(TOKEN)).thenReturn(token(null, 10));
        when(memberMapper.findById(1L)).thenReturn(member(false));
        when(verificationMapper.markUsed(eq(7L), any())).thenReturn(1);

        assertThat(service.verifySignup(TOKEN)).isEqualTo(VerifyResult.VERIFIED);
        verify(memberMapper).updateEmailVerified(1L);
    }

    @Test
    void 만료된_토큰은_EXPIRED() {
        when(verificationMapper.findByToken(TOKEN)).thenReturn(token(null, -1));
        when(memberMapper.findById(1L)).thenReturn(member(false));

        assertThat(service.verifySignup(TOKEN)).isEqualTo(VerifyResult.EXPIRED);
        verify(memberMapper, never()).updateEmailVerified(anyLong());
    }

    @Test
    void 이미_쓴_토큰은_INVALID() {
        when(verificationMapper.findByToken(TOKEN)).thenReturn(token(LocalDateTime.now(Policy.ZONE), 10));
        when(memberMapper.findById(1L)).thenReturn(member(false));

        assertThat(service.verifySignup(TOKEN)).isEqualTo(VerifyResult.INVALID);
    }

    @Test
    void 형식이_틀린_토큰은_DB를_보지_않고_INVALID() {
        assertThat(service.verifySignup(null)).isEqualTo(VerifyResult.INVALID);
        assertThat(service.verifySignup("abc")).isEqualTo(VerifyResult.INVALID);
        assertThat(service.verifySignup("Z".repeat(64))).isEqualTo(VerifyResult.INVALID);
        verify(verificationMapper, never()).findByToken(anyString());
    }

    @Test
    void 재설정용_토큰으로는_가입_인증이_안된다() {
        EmailVerification reset = token(null, 10);
        reset.setPurpose(EmailVerification.RESET);
        when(verificationMapper.findByToken(TOKEN)).thenReturn(reset);

        assertThat(service.verifySignup(TOKEN)).isEqualTo(VerifyResult.INVALID);
    }

    @Test
    void 다른_요청이_먼저_쓴_토큰은_UPDATE_0건이라_인증하지_않는다() {
        when(verificationMapper.findByToken(TOKEN)).thenReturn(token(null, 10));
        when(memberMapper.findById(1L)).thenReturn(member(false));
        when(verificationMapper.markUsed(eq(7L), any())).thenReturn(0);

        assertThat(service.verifySignup(TOKEN)).isEqualTo(VerifyResult.INVALID);
        verify(memberMapper, never()).updateEmailVerified(anyLong());
    }

    @Test
    void 재발송은_간격_안이면_TOO_SOON() {
        when(memberMapper.findById(1L)).thenReturn(member(false));
        when(verificationMapper.findLatestCreatedAt(1L, EmailVerification.SIGNUP))
                .thenReturn(LocalDateTime.now(Policy.ZONE).minusSeconds(5));

        assertThat(service.resendSignupVerification(1L)).isEqualTo(ResendResult.TOO_SOON);
        verify(mailService, never()).enqueue(any(), any(), any(), any(), any(), any());
    }

    @Test
    void 재발송하면_이전_토큰을_만료시키고_새로_보낸다() {
        when(memberMapper.findById(1L)).thenReturn(member(false));
        when(verificationMapper.findLatestCreatedAt(1L, EmailVerification.SIGNUP))
                .thenReturn(LocalDateTime.now(Policy.ZONE).minusSeconds(Policy.EMAIL_RESEND_COOLDOWN_SECONDS + 1));

        assertThat(service.resendSignupVerification(1L)).isEqualTo(ResendResult.SENT);
        verify(verificationMapper).expireUnused(eq(1L), eq(EmailVerification.SIGNUP), any());
        verify(verificationMapper).insert(any());
    }

    @Test
    void 이미_인증된_회원은_재발송하지_않는다() {
        when(memberMapper.findById(1L)).thenReturn(member(true));

        assertThat(service.resendSignupVerification(1L)).isEqualTo(ResendResult.ALREADY_VERIFIED);
        verify(verificationMapper, never()).insert(any());
    }

    @Test
    void 인증을_끄면_가입_즉시_인증되고_메일은_안_보낸다() {
        EmailVerificationService off =
                new EmailVerificationService(verificationMapper, memberMapper, mailService, "http://localhost:8080", false);
        off.issueSignupVerification(member(false));

        verify(memberMapper).updateEmailVerified(1L);
        verify(verificationMapper, never()).insert(any());
        verify(mailService, never()).enqueue(any(), any(), any(), any(), any(), any());
    }

    private Member member(boolean verified) {
        Member m = new Member();
        m.setMemberId(1L);
        m.setNickname("팝콘");
        m.setEmail("user@example.test");
        m.setStatus("ACTIVE");
        m.setEmailVerified(verified);
        return m;
    }

    private EmailVerification token(LocalDateTime usedAt, int expiresInMinutes) {
        EmailVerification v = new EmailVerification();
        v.setVerificationId(7L);
        v.setMemberId(1L);
        v.setToken(TOKEN);
        v.setPurpose(EmailVerification.SIGNUP);
        v.setUsedAt(usedAt);
        v.setExpiresAt(LocalDateTime.now(Policy.ZONE).plusMinutes(expiresInMinutes));
        return v;
    }
}
