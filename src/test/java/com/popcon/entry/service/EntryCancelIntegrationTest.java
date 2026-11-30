package com.popcon.entry.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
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
 * [P] 입장권 구매 취소를 실제 MySQL로: 같은 구매에 취소 요청이 동시에 여러 번 와도 sold_qty는 한 번만 돌아오고
 * 환불 요청(payment_refund CANCEL)도 한 건만 남는다 (entry_hold 행 잠금). 무료 구매는 환불 행을 남기지 않는다.
 * 결제 서버가 남기는 payment 행은 테스트가 직접 넣는다. 로컬 DB에서만 (POPCON_DB_INTEGRATION=true).
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
        "popcon.search.engine-enabled=false",
})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Timeout(120)
class EntryCancelIntegrationTest {
    private static final String LOGIN = "entrycx" + Long.toString(System.nanoTime(), 36).substring(0, 6);
    private static final int CANCELS = 8;

    @Autowired EntryTicketService service;
    @Autowired JdbcTemplate jdbc;

    private long eventId;
    private long ticketTypeId;
    private long memberId;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO event (title, normalized_title, category, sale_type, source, status, start_date,"
                + " end_date, booking_opens_at, booking_closes_at) VALUES ('취소 테스트', '취소테스트', 'POPUP',"
                + " 'ENTRY', 'INTERNAL', 'APPROVED', CURRENT_DATE + INTERVAL 5 DAY, CURRENT_DATE + INTERVAL 7 DAY,"
                + " NOW() - INTERVAL 1 DAY, NOW() + INTERVAL 1 DAY)");
        eventId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO entry_ticket_type (event_id, name, price, total_qty, sold_qty, max_per_member)"
                + " VALUES (?, '일반', 15000, 10, 3, 4)", eventId);
        ticketTypeId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO member (login_id, nickname, email_verified) VALUES (?, '입장권취소', 1)", LOGIN);
        memberId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE r FROM payment_refund r JOIN payment p ON p.payment_id = r.payment_id"
                + " WHERE p.order_type = 'ENTRY' AND p.member_id = ?", memberId);
        jdbc.update("DELETE FROM payment WHERE order_type = 'ENTRY' AND member_id = ?", memberId);
        jdbc.update("DELETE FROM entry_hold WHERE ticket_type_id = ?", ticketTypeId);
        jdbc.update("DELETE FROM entry_ticket_type WHERE ticket_type_id = ?", ticketTypeId);
        jdbc.update("DELETE FROM event WHERE event_id = ?", eventId);
        jdbc.update("DELETE FROM notification WHERE member_id = ?", memberId);
        jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
    }

    @Test
    void 동시_취소는_한_번만_수량을_돌려주고_환불도_한_건만_남긴다() throws Exception {
        long paid = confirmedHold(2, 15000);
        jdbc.update("INSERT INTO payment (order_type, order_id, member_id, amount, status)"
                + " VALUES ('ENTRY', ?, ?, 30000, 'APPROVED')", paid, memberId);
        long free = confirmedHold(1, 0);

        ExecutorService pool = Executors.newFixedThreadPool(CANCELS);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < CANCELS; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    service.cancel(memberId, paid);
                    success.incrementAndGet();
                } catch (EntryException e) {
                    if (e.getStatus() == HttpStatus.CONFLICT) conflict.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) f.get();
        pool.shutdown();

        assertThat(success.get()).isEqualTo(1);
        assertThat(conflict.get()).isEqualTo(CANCELS - 1);
        assertThat(soldQty()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM entry_hold WHERE hold_id = ?", String.class, paid))
                .isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund r JOIN payment p ON p.payment_id = r.payment_id"
                + " WHERE p.order_type = 'ENTRY' AND p.order_id = ? AND r.reason = 'CANCEL' AND r.amount = 30000"
                + " AND r.status = 'REQUESTED'", Integer.class, paid)).isEqualTo(1);
        EntryTicketService.HoldView mine = service.myHolds(memberId).stream()
                .filter(view -> view.holdId() == paid).findFirst().orElseThrow();
        assertThat(mine.refundStatus()).isEqualTo("REQUESTED");
        assertThat(mine.refundAmount()).isEqualTo(30000);

        EntryTicketService.HoldView cancelledFree = service.cancel(memberId, free);
        assertThat(cancelledFree.status()).isEqualTo("CANCELLED");
        assertThat(cancelledFree.refundAmount()).isZero();
        assertThat(soldQty()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund r JOIN payment p ON p.payment_id = r.payment_id"
                + " WHERE p.order_type = 'ENTRY' AND p.member_id = ?", Integer.class, memberId)).isEqualTo(1);
    }

    private long confirmedHold(int qty, int unitPrice) {
        jdbc.update("INSERT INTO entry_hold (ticket_type_id, member_id, qty, unit_price, status, expires_at, confirmed_at)"
                + " VALUES (?, ?, ?, ?, 'CONFIRMED', NOW(), NOW())", ticketTypeId, memberId, qty, unitPrice);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private int soldQty() {
        return jdbc.queryForObject("SELECT sold_qty FROM entry_ticket_type WHERE ticket_type_id = ?",
                Integer.class, ticketTypeId);
    }
}
