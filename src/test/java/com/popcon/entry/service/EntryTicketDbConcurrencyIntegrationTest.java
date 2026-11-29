package com.popcon.entry.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [P] 동시성 테스트 (AGENTS.md 4장): 재고 30장 입장권에 회원 100명이 동시에 1장씩 선점 → 정확히 30건만 성공,
 * entry_ticket_type.held_qty = 30.
 * 실제 MySQL의 조건부 UPDATE 행 잠금을 확인해야 해서 DB가 필요하다. 이 작업 환경에는 쓸 수 있는 DB가 없어 꺼 두었다.
 * TODO(확인 필요): 로컬 DB(compose.local-db.yaml 또는 loadtest)에서 @Disabled를 지우고
 *   POPCON_DB_INTEGRATION=true MYSQL_HOST=... ./gradlew test --tests '*EntryTicketDbConcurrency*' 로 돌린다.
 *   공유 팀 DB에서는 돌리지 않는다 (테스트 행사·권종을 만들고 지운다).
 * 준비: 승인된 ENTRY 행사 1건과 이메일 인증된 테스트 회원 100명(login_id 'lt%')이 있어야 한다.
 */
@Disabled("실제 MySQL이 필요하다. 로컬 테스트 DB에서만 켠다 (클래스 주석 참고)")
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
        "popcon.search.engine-enabled=false",
})
@ActiveProfiles("local")
@Timeout(120)
class EntryTicketDbConcurrencyIntegrationTest {

    private static final int REQUESTS = 100;
    private static final int STOCK = 30;

    @Autowired EntryTicketService service;
    @Autowired JdbcTemplate jdbc;

    private Long ticketTypeId;
    private final List<Long> memberIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        if (ticketTypeId == null) return;
        jdbc.update("DELETE FROM entry_hold WHERE ticket_type_id = ?", ticketTypeId);
        jdbc.update("DELETE FROM entry_ticket_type WHERE ticket_type_id = ?", ticketTypeId);
    }

    @Test
    void 재고_30장에_동시_선점_100건_중_30건만_성공한다() throws Exception {
        Long eventId = jdbc.query("SELECT event_id FROM event WHERE sale_type = 'ENTRY' AND status = 'APPROVED'"
                + " ORDER BY event_id DESC LIMIT 1", rs -> rs.next() ? rs.getLong(1) : null);
        assertThat(eventId).as("승인된 입장권 행사가 있어야 한다").isNotNull();
        jdbc.update("INSERT INTO entry_ticket_type (event_id, name, price, total_qty, max_per_member,"
                + " sale_starts_at, sale_ends_at) VALUES (?, '동시성 테스트', 0, ?, 4,"
                + " NOW() - INTERVAL 1 DAY, NOW() + INTERVAL 1 DAY)", eventId, STOCK);
        ticketTypeId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        memberIds.addAll(jdbc.queryForList("SELECT member_id FROM member WHERE login_id LIKE 'lt%'"
                + " AND email_verified = 1 ORDER BY member_id LIMIT " + REQUESTS, Long.class));
        assertThat(memberIds).hasSize(REQUESTS);

        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (Long memberId : memberIds) {
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    service.hold(memberId, ticketTypeId, 1);
                    success.incrementAndGet();
                } catch (EntryException ignored) {
                    // 재고 부족
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) f.get();
        pool.shutdown();

        assertThat(success.get()).isEqualTo(STOCK);
        assertThat(jdbc.queryForObject("SELECT held_qty FROM entry_ticket_type WHERE ticket_type_id = ?",
                Integer.class, ticketTypeId)).isEqualTo(STOCK);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM entry_hold WHERE ticket_type_id = ? AND status = 'HOLD'",
                Integer.class, ticketTypeId)).isEqualTo(STOCK);
    }
}
