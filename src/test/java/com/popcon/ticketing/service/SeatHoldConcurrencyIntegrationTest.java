package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [T-06] 동시성 테스트 (설계서 9장): 같은 좌석에 동시 선점 100건 → 정확히 1건만 성공.
 * 실제 MySQL의 행 잠금(SELECT ... FOR UPDATE)을 확인해야 해서 부하 테스트 환경 DB로만 돌린다.
 * 실행 (compose.loadtest.yaml 이 떠 있을 때):
 *   POPCON_DB_INTEGRATION=true MYSQL_HOST=127.0.0.1 MYSQL_PORT=3309 MYSQL_DATABASE=popcon_dev
 *   MYSQL_USER=popcon_dev MYSQL_PASSWORD=popcon-dev-db ./gradlew test --tests '*SeatHoldConcurrency*'
 * 대기실·요청 빈도 검사(Redis)는 건너뛰고 DB 트랜잭션(SeatHoldWriter)을 바로 부른다. 만든 예매는 끝나면 지운다.
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
})
@ActiveProfiles({"local", "cluster"})
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Timeout(120)
class SeatHoldConcurrencyIntegrationTest {
    private static final int REQUESTS = 100;

    @Autowired SeatHoldWriter writer;
    @Autowired TicketingBookingMapper mapper;
    @Autowired JdbcTemplate jdbc;

    private Long seatId;
    private final List<Long> memberIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        if (seatId == null) return;
        String members = String.join(",", memberIds.stream().map(String::valueOf).toList());
        jdbc.update("DELETE ri FROM reservation_item ri JOIN reservation r ON r.reservation_id = ri.reservation_id"
                + " WHERE ri.seat_id = ? AND r.member_id IN (" + members + ")", seatId);
        jdbc.update("DELETE FROM reservation WHERE member_id IN (" + members + ")"
                + " AND NOT EXISTS (SELECT 1 FROM reservation_item ri WHERE ri.reservation_id = reservation.reservation_id)");
        jdbc.update("UPDATE layout_seat SET status = 'AVAILABLE', hold_member_id = NULL, hold_expires_at = NULL"
                + " WHERE seat_id = ? AND status = 'HOLD'", seatId);
    }

    @Test
    void 같은_좌석_동시_선점_100건_중_1건만_성공한다() throws Exception {
        Long ticketingId = jdbc.query("SELECT t.ticketing_id FROM ticketing t JOIN event e ON e.event_id = t.event_id"
                        + " WHERE e.status = 'APPROVED' AND e.sale_type = 'SEAT' AND t.booking_opens_at <= NOW()"
                        + " AND t.booking_closes_at > NOW() ORDER BY t.ticketing_id DESC LIMIT 1",
                rs -> rs.next() ? rs.getLong(1) : null);
        assertThat(ticketingId).as("판매 중인 지정석 티켓팅이 있어야 한다 (06-trial-seed.sql)").isNotNull();
        BookingTicketing ticketing = mapper.findBookingTicketing(ticketingId);
        seatId = jdbc.query("SELECT seat_id FROM layout_seat WHERE layout_id = ? AND status = 'AVAILABLE'"
                + " ORDER BY seat_id DESC LIMIT 1", rs -> rs.next() ? rs.getLong(1) : null, ticketing.layoutId());
        assertThat(seatId).as("빈 좌석이 있어야 한다").isNotNull();
        // 이 행사에 아무것도 없는 테스트 회원 100명 (매수 제한에 걸리지 않게)
        memberIds.addAll(jdbc.queryForList("SELECT m.member_id FROM member m WHERE m.login_id LIKE 'lt%'"
                + " AND NOT EXISTS (SELECT 1 FROM reservation r WHERE r.member_id = m.member_id AND r.event_id = ?)"
                + " ORDER BY m.member_id DESC LIMIT " + REQUESTS, Long.class, ticketing.eventId()));
        assertThat(memberIds).hasSize(REQUESTS);

        CountDownLatch ready = new CountDownLatch(REQUESTS);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();
        // 100건이 모두 출발선(ready)에 서야 하므로 스레드도 100개 (DB 커넥션은 풀 크기만큼 순서대로 쓴다)
        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        List<Future<?>> futures = new ArrayList<>();
        for (long memberId : memberIds) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    writer.hold(ticketing, memberId, List.of(seatId), LocalDateTime.now(Policy.ZONE));
                    success.incrementAndGet();
                } catch (BookingException e) {
                    if (e.getStatus() == HttpStatus.CONFLICT) conflict.incrementAndGet();
                    else throw e;
                }
                return null;
            }));
        }
        ready.await();
        start.countDown();
        for (Future<?> future : futures) future.get();
        pool.shutdown();

        assertThat(success.get()).isEqualTo(1);
        assertThat(conflict.get()).isEqualTo(REQUESTS - 1);
        Integer holds = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_item WHERE seat_id = ?"
                + " AND status IN ('PENDING', 'CONFIRMED')", Integer.class, seatId);
        assertThat(holds).isEqualTo(1);
    }
}
