package com.popcon.entry.service;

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
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [P] 동시성 테스트 (AGENTS.md 4장): 재고 30장 입장권에 회원 100명이 동시에 1장씩 선점 → 정확히 30건만 성공,
 * entry_ticket_type.held_qty = 30. 실제 MySQL의 조건부 UPDATE 행 잠금을 확인한다.
 * 실제 DB가 있어야 해서 기본으로는 건너뛴다 (SeatHoldConcurrencyIntegrationTest와 같은 방식).
 * 테스트 행사·권종·회원 100명을 만들고 끝나면 지운다. 공유 팀 DB에서는 돌리지 않는다 (빈 로컬 DB에서만).
 * 실행: POPCON_DB_INTEGRATION=true MYSQL_HOST=... MYSQL_PORT=... MYSQL_DATABASE=... MYSQL_USER=... MYSQL_PASSWORD=...
 *       ./gradlew test --tests '*EntryTicketDbConcurrency*'
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
        "popcon.search.engine-enabled=false",
})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Timeout(120)
class EntryTicketDbConcurrencyIntegrationTest {

    private static final int REQUESTS = 100;
    private static final int STOCK = 30;
    private static final String LOGIN_PREFIX = "entrylt";

    @Autowired EntryTicketService service;
    @Autowired JdbcTemplate jdbc;

    private Long eventId;
    private Long ticketTypeId;

    @AfterEach
    void cleanUp() {
        if (ticketTypeId != null) {
            jdbc.update("DELETE FROM entry_hold WHERE ticket_type_id = ?", ticketTypeId);
            jdbc.update("DELETE FROM entry_ticket_type WHERE ticket_type_id = ?", ticketTypeId);
        }
        if (eventId != null) {
            jdbc.update("DELETE FROM event WHERE event_id = ?", eventId);
        }
        jdbc.update("DELETE FROM member WHERE login_id LIKE '" + LOGIN_PREFIX + "%'");
    }

    private void createTicketType() {
        jdbc.update("INSERT INTO event (title, normalized_title, category, sale_type, source, status, start_date,"
                + " end_date, booking_opens_at, booking_closes_at) VALUES ('동시성 테스트', '동시성테스트', 'POPUP',"
                + " 'ENTRY', 'INTERNAL', 'APPROVED', CURRENT_DATE, CURRENT_DATE + INTERVAL 7 DAY,"
                + " NOW() - INTERVAL 1 DAY, NOW() + INTERVAL 1 DAY)");
        eventId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO entry_ticket_type (event_id, name, price, total_qty, max_per_member)"
                + " VALUES (?, '동시성 테스트', 0, ?, 4)", eventId, STOCK);
        ticketTypeId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 공통 규칙 4: 같은 회원이 2매씩 동시에 5번 선점해도 한도 4매까지만 (2건) 성공한다 */
    @Test
    void 같은_회원의_동시_선점은_1인_한도를_넘지_않는다() throws Exception {
        createTicketType();
        jdbc.update("INSERT INTO member (login_id, nickname, email_verified) VALUES (?, ?, 1)",
                LOGIN_PREFIX + "same", "동시성같은회원");
        long memberId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        ExecutorService pool = Executors.newFixedThreadPool(Policy.HOLD_RATE_LIMIT_COUNT);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < Policy.HOLD_RATE_LIMIT_COUNT; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    service.hold(memberId, ticketTypeId, 2);
                    success.incrementAndGet();
                } catch (EntryException ignored) {
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) f.get();
        pool.shutdown();

        assertThat(success.get()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(qty), 0) FROM entry_hold WHERE ticket_type_id = ?"
                + " AND member_id = ? AND status = 'HOLD'", Integer.class, ticketTypeId, memberId)).isEqualTo(4);
    }

    @Test
    void 재고_30장에_동시_선점_100건_중_30건만_성공한다() throws Exception {
        createTicketType();
        List<Long> memberIds = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            jdbc.update("INSERT INTO member (login_id, nickname, email_verified) VALUES (?, ?, 1)",
                    LOGIN_PREFIX + i, "동시성" + i);
            memberIds.add(jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
        }

        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger soldOut = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (Long memberId : memberIds) {
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    service.hold(memberId, ticketTypeId, 1);
                    success.incrementAndGet();
                } catch (EntryException e) {
                    soldOut.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) f.get();
        pool.shutdown();

        assertThat(success.get()).isEqualTo(STOCK);
        assertThat(soldOut.get()).isEqualTo(REQUESTS - STOCK);
        assertThat(jdbc.queryForObject("SELECT held_qty FROM entry_ticket_type WHERE ticket_type_id = ?",
                Integer.class, ticketTypeId)).isEqualTo(STOCK);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM entry_hold WHERE ticket_type_id = ? AND status = 'HOLD'",
                Integer.class, ticketTypeId)).isEqualTo(STOCK);
    }
}
