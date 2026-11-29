package com.popcon.groupbooking.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.service.BookingException;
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
 * [T-20] 동시성 테스트 (AGENTS.md 4장): 그룹 50개(회원 100명)가 같은 붙은 좌석 2석을 동시에 고르면 정확히 1개 그룹만 성공한다.
 * 실제 MySQL의 행 잠금(SELECT ... FOR UPDATE)을 확인해야 해서 DB가 있을 때만 돈다 (없으면 건너뛴다 = @Disabled와 같은 효과).
 * 실행 (compose.loadtest.yaml 이 떠 있을 때, SeatHoldConcurrencyIntegrationTest와 같은 테스트 회원 lt%):
 *   POPCON_DB_INTEGRATION=true MYSQL_HOST=127.0.0.1 MYSQL_PORT=3309 MYSQL_DATABASE=popcon_dev
 *   MYSQL_USER=popcon_dev MYSQL_PASSWORD=popcon-dev-db ./gradlew test --tests '*GroupBookingConcurrency*'
 * 공유 원격 DB에서는 돌리지 않는다. 만든 그룹·예매는 끝나면 지운다.
 * TODO(확인 필요): 아직 실제 DB에서 돌려 보지 못했다 (작성 환경에 DB 없음).
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
})
@ActiveProfiles({"local", "cluster"})
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Timeout(180)
class GroupBookingConcurrencyIntegrationTest {
    private static final int GROUPS = 50;

    @Autowired GroupBookingWriter writer;
    @Autowired TicketingBookingMapper mapper;
    @Autowired JdbcTemplate jdbc;

    private final List<Long> groupIds = new ArrayList<>();
    private final List<Long> memberIds = new ArrayList<>();
    private List<Long> seatIds = List.of();

    @AfterEach
    void cleanUp() {
        if (!groupIds.isEmpty()) {
            String groups = join(groupIds);
            List<Long> reservationIds = jdbc.queryForList("SELECT reservation_id FROM group_booking_member"
                    + " WHERE reservation_id IS NOT NULL AND group_booking_id IN (" + groups + ")", Long.class);
            jdbc.update("DELETE FROM group_booking_member WHERE group_booking_id IN (" + groups + ")");
            jdbc.update("DELETE FROM group_booking WHERE group_booking_id IN (" + groups + ")");
            if (!reservationIds.isEmpty()) {
                String ids = join(reservationIds);
                jdbc.update("DELETE FROM reservation_item WHERE reservation_id IN (" + ids + ")");
                jdbc.update("DELETE FROM reservation WHERE reservation_id IN (" + ids + ")");
            }
        }
        if (!seatIds.isEmpty()) {
            jdbc.update("UPDATE layout_seat SET status = 'AVAILABLE', hold_member_id = NULL, hold_expires_at = NULL"
                    + " WHERE status = 'HOLD' AND seat_id IN (" + join(seatIds) + ")");
        }
    }

    @Test
    void 같은_좌석을_동시에_고른_그룹_중_하나만_성공한다() throws Exception {
        Long ticketingId = jdbc.query("SELECT t.ticketing_id FROM ticketing t JOIN event e ON e.event_id = t.event_id"
                        + " WHERE e.status = 'APPROVED' AND e.sale_type = 'SEAT' AND t.booking_opens_at <= NOW()"
                        + " AND t.booking_closes_at > NOW()"
                        + " AND NOT EXISTS (SELECT 1 FROM lottery l WHERE l.event_id = t.event_id)"
                        + " ORDER BY t.ticketing_id DESC LIMIT 1",
                rs -> rs.next() ? rs.getLong(1) : null);
        assertThat(ticketingId).as("판매 중인 선착순 지정석 티켓팅이 있어야 한다").isNotNull();
        BookingTicketing ticketing = mapper.findBookingTicketing(ticketingId);
        seatIds = jdbc.query("SELECT a.seat_id, b.seat_id FROM layout_seat a JOIN layout_seat b"
                        + " ON b.layout_id = a.layout_id AND b.grid_row = a.grid_row AND b.grid_column = a.grid_column + 1"
                        + " WHERE a.layout_id = ? AND a.status = 'AVAILABLE' AND b.status = 'AVAILABLE'"
                        + " ORDER BY a.seat_id DESC LIMIT 1",
                rs -> rs.next() ? List.of(rs.getLong(1), rs.getLong(2)) : List.<Long>of(), ticketing.layoutId());
        assertThat(seatIds).as("붙은 빈 좌석 2석이 있어야 한다").hasSize(2);
        memberIds.addAll(jdbc.queryForList("SELECT m.member_id FROM member m WHERE m.login_id LIKE 'lt%'"
                + " AND NOT EXISTS (SELECT 1 FROM reservation r WHERE r.member_id = m.member_id AND r.event_id = ?)"
                + " AND NOT EXISTS (SELECT 1 FROM group_booking_member gm WHERE gm.member_id = m.member_id AND gm.event_id = ?)"
                + " ORDER BY m.member_id DESC LIMIT " + GROUPS * 2, Long.class, ticketing.eventId(), ticketing.eventId()));
        assertThat(memberIds).hasSize(GROUPS * 2);

        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        List<Long> leaders = new ArrayList<>();
        for (int i = 0; i < GROUPS; i++) {
            long leader = memberIds.get(i * 2);
            long groupId = writer.create(ticketing, leader, now);
            groupIds.add(groupId);
            leaders.add(leader);
            String code = jdbc.queryForObject("SELECT invite_code FROM group_booking WHERE group_booking_id = ?",
                    String.class, groupId);
            writer.join(code, memberIds.get(i * 2 + 1), now);
        }

        CountDownLatch ready = new CountDownLatch(GROUPS);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(GROUPS);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < GROUPS; i++) {
            long groupId = groupIds.get(i);
            long leader = leaders.get(i);
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    writer.selectSeats(groupId, leader, seatIds, LocalDateTime.now(Policy.ZONE));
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
        assertThat(conflict.get()).isEqualTo(GROUPS - 1);
        Integer held = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_item WHERE status = 'PENDING'"
                + " AND seat_id IN (" + join(seatIds) + ")", Integer.class);
        assertThat(held).isEqualTo(2);
        Integer paying = jdbc.queryForObject("SELECT COUNT(*) FROM group_booking WHERE status = 'PAYING'"
                + " AND group_booking_id IN (" + join(groupIds) + ")", Integer.class);
        assertThat(paying).isEqualTo(1);
    }

    private static String join(List<Long> ids) {
        return String.join(",", ids.stream().map(String::valueOf).toList());
    }
}
