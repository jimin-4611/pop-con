package com.popcon.member.service;

import com.popcon.member.domain.EmailVerification;
import com.popcon.member.service.AccountRecoveryService.ResetResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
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
 * [M-03] 같은 재설정 링크로 동시에 100번 바꿔도 정확히 한 번만 바뀌는지 실제 DB로 확인한다
 * (email_verification.used_at 조건부 UPDATE, AGENTS.md 4장 테스트 규칙).
 * <p>
 * 비활성: 이 PC에는 로컬 DB가 없고, local 프로필은 팀 공유 원격 DB(.env)에 붙어서 테스트 회원을 쓰면 안 된다.
 * 로컬 docker DB(compose team-dev)를 띄운 뒤 @Disabled를 지우고 MYSQL_HOST=127.0.0.1 등으로 돌린다.
 * 테스트 회원은 끝나면 지운다.
 */
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true") // 로컬 DB에서만. 공유 원격 DB에서는 돌리지 않는다
@SpringBootTest(properties = "popcon.email-verification.enabled=false")
@ActiveProfiles("local")
@Timeout(60)
class PasswordResetConcurrencyIntegrationTest {

    private static final int REQUESTS = 100;

    @Autowired AccountRecoveryService recoveryService;
    @Autowired JdbcTemplate jdbc;

    private Long memberId;

    @AfterEach
    void cleanUp() {
        if (memberId != null) {
            jdbc.update("DELETE FROM mail_outbox WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM email_verification WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
        }
    }

    @Test
    void 같은_링크로_동시에_바꾸면_한_번만_성공한다() throws Exception {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000_000L), 36);
        String loginId = "rt" + suffix;
        String email = "reset-" + suffix + "@example.test";
        jdbc.update("INSERT INTO member (login_id, password, name, nickname, email, email_verified, role, status) "
                + "VALUES (?, ?, '재설정', '재설정', ?, 1, 'ROLE_USER', 'ACTIVE')", loginId, "{noop}old", email);
        memberId = jdbc.queryForObject("SELECT member_id FROM member WHERE login_id = ?", Long.class, loginId);

        recoveryService.sendPasswordResetMail(loginId, email);
        String token = jdbc.queryForObject("SELECT token FROM email_verification WHERE member_id = ? AND purpose = ?",
                String.class, memberId, EmailVerification.RESET);

        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResetResult>> results = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            String password = "newPass" + i + "!";
            Callable<ResetResult> call = () -> {
                start.await();
                return recoveryService.resetPassword(token, password);
            };
            results.add(pool.submit(call));
        }
        start.countDown();
        int done = 0;
        for (Future<ResetResult> f : results) {
            if (f.get() == ResetResult.DONE) done++;
        }
        pool.shutdown();

        assertThat(done).isEqualTo(1);
    }
}
