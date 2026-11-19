package com.popcon.member.service;

import com.popcon.member.domain.Member;
import com.popcon.member.dto.SignupForm;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.service.EmailVerificationService.VerifyResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [M-10] 실제 DB로 확인하는 통합 테스트. 로컬 DB에서만 돌린다.
 * 실행: POPCON_DB_INTEGRATION=true 와 로컬 DB 접속 환경변수(MYSQL_HOST=127.0.0.1 등)를 주고 gradlew test
 * 테스트 회원은 끝나면 지운다.
 */
@SpringBootTest(properties = "popcon.email-verification.enabled=true")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Timeout(60)
class EmailVerificationIntegrationTest {

    @Autowired MemberService memberService;
    @Autowired EmailVerificationService verificationService;
    @Autowired MemberMapper memberMapper;
    @Autowired JdbcTemplate jdbc;

    private final List<Long> createdMemberIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long id : createdMemberIds) {
            jdbc.update("DELETE FROM mail_outbox WHERE member_id = ?", id);
            jdbc.update("DELETE FROM email_verification WHERE member_id = ?", id);
            jdbc.update("DELETE FROM member WHERE member_id = ?", id);
        }
    }

    @Test
    void 가입하면_인증_토큰과_발송함_메일이_함께_생긴다() {
        Long memberId = signup();

        Integer tokens = jdbc.queryForObject(
                "SELECT COUNT(*) FROM email_verification WHERE member_id = ? AND purpose = 'SIGNUP' AND used_at IS NULL",
                Integer.class, memberId);
        Integer mails = jdbc.queryForObject(
                "SELECT COUNT(*) FROM mail_outbox WHERE member_id = ? AND mail_type = 'SIGNUP_VERIFY'",
                Integer.class, memberId);
        assertThat(tokens).isEqualTo(1);
        assertThat(mails).isEqualTo(1);
        assertThat(memberMapper.findById(memberId).isEmailVerified()).isFalse();
    }

    @Test
    void 같은_링크를_동시에_100번_눌러도_VERIFIED는_정확히_1번() throws Exception {
        Long memberId = signup();
        String token = jdbc.queryForObject(
                "SELECT token FROM email_verification WHERE member_id = ? AND purpose = 'SIGNUP'", String.class, memberId);

        int requests = 100;
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<VerifyResult>> futures = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            Callable<VerifyResult> call = () -> {
                start.await();
                return verificationService.verifySignup(token);
            };
            futures.add(pool.submit(call));
        }
        start.countDown();
        int verified = 0;
        for (Future<VerifyResult> f : futures) {
            if (f.get() == VerifyResult.VERIFIED) {
                verified++;
            }
        }
        pool.shutdown();

        assertThat(verified).isEqualTo(1);
        assertThat(memberMapper.findById(memberId).isEmailVerified()).isTrue();
        assertThat(verificationService.verifySignup(token)).isEqualTo(VerifyResult.ALREADY_VERIFIED);
    }

    @Test
    void 재발송하면_이전_링크는_쓸_수_없다() {
        Long memberId = signup();
        String oldToken = jdbc.queryForObject(
                "SELECT token FROM email_verification WHERE member_id = ? AND purpose = 'SIGNUP'", String.class, memberId);
        // 재발송 간격 검사를 넘기기 위해 발급 시각을 과거로 돌린다
        jdbc.update("UPDATE email_verification SET created_at = created_at - INTERVAL 1 HOUR WHERE member_id = ?", memberId);

        assertThat(verificationService.resendSignupVerification(memberId))
                .isEqualTo(EmailVerificationService.ResendResult.SENT);
        assertThat(verificationService.verifySignup(oldToken)).isEqualTo(VerifyResult.EXPIRED);

        String newToken = jdbc.queryForObject(
                "SELECT token FROM email_verification WHERE member_id = ? AND purpose = 'SIGNUP' AND used_at IS NULL "
                        + "ORDER BY verification_id DESC LIMIT 1", String.class, memberId);
        assertThat(verificationService.verifySignup(newToken)).isEqualTo(VerifyResult.VERIFIED);
    }

    private Long signup() {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        SignupForm form = new SignupForm();
        form.setLoginId("it" + suffix);
        form.setPassword("test1234!");
        form.setPasswordConfirm("test1234!");
        form.setName("테스트");
        form.setNickname("통합" + suffix);
        form.setEmail("it" + suffix + "@example.test");
        form.setPhone("01012345678");
        form.setBirthDate(java.time.LocalDate.of(2000, 1, 1));
        form.setGender("M");
        form.setAgreeAge(true);
        form.setAgreeTerms(true);
        form.setAgreePrivacy(true);
        form.setAgreeIdentity(true);
        Long id = memberService.signup(form);
        createdMemberIds.add(id);
        Member m = memberMapper.findById(id);
        assertThat(m).isNotNull();
        return id;
    }
}
