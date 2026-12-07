package com.popcon.search.service;

import com.popcon.common.constant.Policy;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [S] 동시성 테스트 (AGENTS.md 4장): 한 회원이 서로 다른 검색어 15개를 동시에 저장해도 교착 상태 없이
 * 모두 성공하고 최근 검색어는 정확히 Policy.SEARCH_HISTORY_SIZE개 남아야 한다.
 * 실제 MySQL 잠금을 봐야 해서 team-dev 스키마(docker/team-dev/mysql 01~04)가 들어간 빈 로컬 DB에서만 돌린다.
 * 공유 팀 DB에서는 돌리지 않는다 (회원 행을 만들고 지운다).
 * 실행: POPCON_DB_INTEGRATION=true MYSQL_HOST=... MYSQL_PORT=... MYSQL_DATABASE=... MYSQL_USER=... MYSQL_PASSWORD=...
 *       ./gradlew test --tests '*SearchHistoryConcurrencyIntegrationTest'
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
        "popcon.search.engine-enabled=false",
})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Timeout(120)
class SearchHistoryConcurrencyIntegrationTest {

    private static final int REQUESTS = 15;

    @Autowired SearchHistoryService service;
    @Autowired JdbcTemplate jdbc;

    private final String login = "sh" + Long.toString(System.nanoTime(), 36);

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM member WHERE login_id = ?", login);
    }

    @Test
    void 한_회원이_검색어_15개를_동시에_저장해도_교착_없이_최근_N개가_남는다() throws Exception {
        jdbc.update("INSERT INTO member (login_id, nickname, email, email_verified, role, status)"
                + " VALUES (?, ?, ?, 1, 'ROLE_USER', 'ACTIVE')", login, login, login + "@popcon.invalid");
        long memberId = jdbc.queryForObject("SELECT member_id FROM member WHERE login_id = ?", Long.class, login);

        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            String keyword = "동시 검색 " + i;
            futures.add(pool.submit(() -> {
                start.await();
                service.record(memberId, keyword);
                return null;
            }));
        }
        start.countDown();
        // 교착 상태(DeadlockLoserDataAccessException)가 나면 여기서 테스트가 실패한다
        for (Future<?> future : futures) future.get();
        pool.shutdown();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_search_history WHERE member_id = ?",
                Integer.class, memberId)).isEqualTo(Policy.SEARCH_HISTORY_SIZE);
    }
}
