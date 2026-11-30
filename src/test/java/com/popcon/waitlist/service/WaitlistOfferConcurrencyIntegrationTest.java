package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.SeatReturnService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [W-03][W-04] 동시성 테스트 (AGENTS.md 4장): 실제 MySQL의 행 잠금이 필요하다.
 * <ol>
 *   <li>같은 구매권으로 동시에 구매 100건 → 예매(PENDING)는 정확히 1건, 나머지는 같은 예매를 돌려받거나 409</li>
 *   <li>같은 좌석을 동시에 반환 100건 → 대기자 구매권은 정확히 1건 (좌석당 유효 구매권 1건, active_seat_id UNIQUE)</li>
 * </ol>
 * 지금은 DB가 없는 환경이라 끈다. 부하 테스트 DB(compose.loadtest.yaml, 06-trial-seed.sql의 lt% 회원)가 떠 있을 때
 * {@code @Disabled}를 지우고 SeatHoldConcurrencyIntegrationTest와 같은 환경변수로 실행한다:
 *   MYSQL_HOST=127.0.0.1 MYSQL_PORT=3309 MYSQL_DATABASE=popcon_dev MYSQL_USER=popcon_dev MYSQL_PASSWORD=...
 *   ./gradlew test --tests '*WaitlistOfferConcurrency*'
 * 만든 대기·구매권·예매는 끝나면 지운다. 공유 원격 DB에서는 돌리지 않는다.
 */
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true") // 로컬 DB에서만. 공유 원격 DB에서는 돌리지 않는다
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
})
@ActiveProfiles({"local", "cluster"})
@Timeout(120)
class WaitlistOfferConcurrencyIntegrationTest {
    private static final int REQUESTS = 100;

    @Autowired WaitlistOfferService offerService;
    @Autowired SeatReturnService seatReturn;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    private Long seatId;
    private Long eventId;
    private final List<Long> waitlistIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        if (seatId == null) return;
        jdbc.update("DELETE ri FROM reservation_item ri WHERE ri.seat_id = ? AND ri.status = 'PENDING'", seatId);
        for (long waitlistId : waitlistIds) {
            jdbc.update("DELETE FROM waitlist_offer WHERE waitlist_id = ?", waitlistId);
            jdbc.update("DELETE FROM waitlist WHERE waitlist_id = ?", waitlistId);
        }
        jdbc.update("DELETE FROM reservation WHERE event_id = ? AND status = 'PENDING'"
                + " AND NOT EXISTS (SELECT 1 FROM reservation_item ri WHERE ri.reservation_id = reservation.reservation_id)",
                eventId);
        jdbc.update("UPDATE layout_seat SET status = 'AVAILABLE', hold_member_id = NULL, hold_expires_at = NULL"
                + " WHERE seat_id = ?", seatId);
    }

    /** 판매 중 행사의 빈 좌석 하나와 그 행사에 아무것도 없는 테스트 회원들 */
    private List<Long> prepare(int members) {
        var row = jdbc.queryForMap("SELECT t.event_id, t.seat_layout_id FROM ticketing t JOIN event e ON e.event_id = t.event_id"
                + " WHERE e.status = 'APPROVED' AND e.sale_type = 'SEAT' AND t.booking_opens_at <= NOW()"
                + " AND t.booking_closes_at > NOW() AND NOT EXISTS (SELECT 1 FROM lottery l WHERE l.event_id = t.event_id)"
                + " ORDER BY t.ticketing_id DESC LIMIT 1");
        eventId = ((Number) row.get("event_id")).longValue();
        seatId = jdbc.queryForObject("SELECT seat_id FROM layout_seat WHERE layout_id = ? AND status = 'AVAILABLE'"
                + " ORDER BY seat_id DESC LIMIT 1", Long.class, ((Number) row.get("seat_layout_id")).longValue());
        List<Long> memberIds = jdbc.queryForList("SELECT m.member_id FROM member m WHERE m.login_id LIKE 'lt%'"
                + " AND m.status = 'ACTIVE' AND NOT EXISTS (SELECT 1 FROM reservation r WHERE r.member_id = m.member_id"
                + " AND r.event_id = ?) AND NOT EXISTS (SELECT 1 FROM waitlist w WHERE w.member_id = m.member_id"
                + " AND w.event_id = ?) ORDER BY m.member_id DESC LIMIT " + members, Long.class, eventId, eventId);
        assertThat(memberIds).hasSize(members);
        return memberIds;
    }

    private long insertWaitlist(long memberId, String status) {
        jdbc.update("INSERT INTO waitlist (event_id, member_id, qty, status) VALUES (?, ?, 1, ?)", eventId, memberId, status);
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        waitlistIds.add(id);
        return id;
    }

    @Test
    void 같은_구매권_동시_구매_100건에도_예매는_1건이다() throws Exception {
        long memberId = prepare(1).get(0);
        LocalDateTime expires = LocalDateTime.now(Policy.ZONE).plusMinutes(Policy.WAITLIST_OFFER_MINUTES);
        long waitlistId = insertWaitlist(memberId, "OFFERED");
        jdbc.update("INSERT INTO waitlist_offer (waitlist_id, event_id, member_id, seat_id, status, expires_at, issued_hour)"
                + " VALUES (?, ?, ?, ?, 'OFFERED', ?, 12)", waitlistId, eventId, memberId, seatId, expires);
        jdbc.update("UPDATE layout_seat SET status = 'HOLD', hold_member_id = ?, hold_expires_at = ? WHERE seat_id = ?",
                memberId, expires, seatId);

        Set<Long> reservations = ConcurrentHashMap.newKeySet();
        AtomicInteger conflict = new AtomicInteger();
        run(REQUESTS, i -> {
            try {
                HoldResponse response = offerService.purchase(memberId, waitlistId);
                reservations.add(response.reservationId());
            } catch (BookingException e) {
                if (e.getStatus() == HttpStatus.CONFLICT) conflict.incrementAndGet();
                else throw e;
            }
        });

        assertThat(reservations).hasSize(1);
        Integer items = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_item WHERE seat_id = ? AND status = 'PENDING'",
                Integer.class, seatId);
        assertThat(items).isEqualTo(1);
    }

    @Test
    void 같은_좌석_동시_반환_100건에도_구매권은_1건이다() throws Exception {
        List<Long> members = prepare(REQUESTS + 1);
        long holder = members.get(0);
        // 대기자 100명 (모든 등급, 1매)
        for (long waiter : members.subList(1, members.size())) insertWaitlist(waiter, "WAITING");
        jdbc.update("UPDATE layout_seat SET status = 'HOLD', hold_member_id = ?, hold_expires_at = ? WHERE seat_id = ?",
                holder, LocalDateTime.now(Policy.ZONE).plusMinutes(1), seatId);

        run(REQUESTS, i -> tx.executeWithoutResult(status -> {
            jdbc.queryForList("SELECT seat_id FROM layout_seat WHERE seat_id = ? FOR UPDATE", seatId);
            seatReturn.returnHeldSeats(eventId, List.of(seatId), holder);
        }));

        Integer offers = jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_offer WHERE seat_id = ? AND status = 'OFFERED'",
                Integer.class, seatId);
        assertThat(offers).isEqualTo(1);
        Integer offered = jdbc.queryForObject("SELECT COUNT(*) FROM waitlist WHERE event_id = ? AND status = 'OFFERED'"
                + " AND member_id <> ?", Integer.class, eventId, holder);
        assertThat(offered).isEqualTo(1);
    }

    private interface Body {
        void run(int index) throws Exception;
    }

    private static void run(int requests, Body body) throws Exception {
        CountDownLatch ready = new CountDownLatch(requests);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            int index = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                body.run(index);
                return null;
            }));
        }
        ready.await();
        start.countDown();
        for (Future<?> future : futures) future.get();
        pool.shutdown();
    }
}
