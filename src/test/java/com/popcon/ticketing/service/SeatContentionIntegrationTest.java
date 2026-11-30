package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.BookingDtos.PaymentResultMessage;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * [T-06][T-08] 실제 MySQL로 확인한다:
 * 다른 트랜잭션이 잡고 있는 좌석은 잠금을 기다리지 않고 바로 409, 확정할 수 없는 승인 결제는 한 번만 전액 환불 요청.
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
})
@ActiveProfiles({"local", "cluster"})
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Timeout(60)
class SeatContentionIntegrationTest {
    @Autowired SeatHoldWriter writer;
    @Autowired ReservationStateService stateService;
    @Autowired TicketingBookingMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    private final List<Long> reservations = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (long id : reservations) {
            jdbc.update("DELETE r FROM payment_refund r JOIN payment p ON p.payment_id = r.payment_id"
                    + " WHERE p.order_type = 'RESERVATION' AND p.order_id = ?", id);
            jdbc.update("DELETE FROM payment WHERE order_type = 'RESERVATION' AND order_id = ?", id);
            jdbc.update("DELETE FROM reservation WHERE reservation_id = ?", id);
        }
    }

    private BookingTicketing openTicketing() {
        Long ticketingId = jdbc.query("SELECT t.ticketing_id FROM ticketing t JOIN event e ON e.event_id = t.event_id"
                        + " WHERE e.status = 'APPROVED' AND e.sale_type = 'SEAT' AND t.booking_opens_at <= NOW()"
                        + " AND t.booking_closes_at > NOW() ORDER BY t.ticketing_id DESC LIMIT 1",
                rs -> rs.next() ? rs.getLong(1) : null);
        assertThat(ticketingId).as("판매 중인 지정석 티켓팅이 있어야 한다").isNotNull();
        return mapper.findBookingTicketing(ticketingId);
    }

    private long freeMember(long eventId) {
        return jdbc.queryForObject("SELECT m.member_id FROM member m WHERE m.login_id LIKE 'lt%' AND m.status = 'ACTIVE'"
                + " AND NOT EXISTS (SELECT 1 FROM reservation r WHERE r.member_id = m.member_id AND r.event_id = ?)"
                + " ORDER BY m.member_id LIMIT 1", Long.class, eventId);
    }

    @Test
    void aSeatLockedByAnotherTransactionIsRejectedImmediatelyInsteadOfWaiting() throws Exception {
        BookingTicketing ticketing = openTicketing();
        long seatId = jdbc.queryForObject("SELECT seat_id FROM layout_seat WHERE layout_id = ? AND status = 'AVAILABLE'"
                + " ORDER BY seat_id DESC LIMIT 1", Long.class, ticketing.layoutId());
        long memberId = freeMember(ticketing.eventId());
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Void> other = CompletableFuture.runAsync(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.queryForList("SELECT seat_id FROM layout_seat WHERE seat_id = ? FOR UPDATE", seatId);
            locked.countDown();
            try {
                release.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

        long startedAt = System.nanoTime();
        try {
            assertThatThrownBy(() -> writer.hold(ticketing, memberId, List.of(seatId), LocalDateTime.now(Policy.ZONE)))
                    .isInstanceOfSatisfying(SeatTakenException.class,
                            e -> assertThat(e.takenSeatIds()).containsExactly(seatId));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
            assertThat(elapsedMillis).as("잠금 대기 없이 바로 실패 (기본 대기 시간 50초)").isLessThan(2_000);
        } finally {
            release.countDown();
            other.get(20, TimeUnit.SECONDS);
        }
        Integer items = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_item ri JOIN reservation r"
                + " ON r.reservation_id = ri.reservation_id WHERE r.member_id = ? AND ri.seat_id = ?", Integer.class, memberId, seatId);
        assertThat(items).as("실패한 선점은 롤백").isZero();
    }

    private long approvedPaymentFor(String reservationStatus, int amount) {
        BookingTicketing ticketing = openTicketing();
        long memberId = freeMember(ticketing.eventId());
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("INSERT INTO reservation (member_id, event_id, status, total_amount)"
                    + " VALUES (?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, memberId);
            ps.setLong(2, ticketing.eventId());
            ps.setString(3, reservationStatus);
            ps.setInt(4, amount);
            return ps;
        }, key);
        long reservationId = key.getKey().longValue();
        reservations.add(reservationId);
        jdbc.update("INSERT INTO payment (order_type, order_id, member_id, amount, status, pg_tid, approved_at)"
                + " VALUES ('RESERVATION', ?, ?, ?, 'APPROVED', ?, NOW(3))", reservationId, memberId, amount, "it-void-" + reservationId);
        return reservationId;
    }

    private PaymentResultMessage approved(long reservationId, int amount) {
        long memberId = jdbc.queryForObject("SELECT member_id FROM reservation WHERE reservation_id = ?", Long.class, reservationId);
        return new PaymentResultMessage("RESERVATION", reservationId, memberId, "APPROVED", amount, "it-void-" + reservationId);
    }

    @Test
    void anApprovalForAnExpiredReservationRequestsOneFullRefundEvenIfTheMessageRepeats() {
        long reservationId = approvedPaymentFor("EXPIRED", 30_000);

        stateService.applyPaymentResult(approved(reservationId, 30_000));
        stateService.applyPaymentResult(approved(reservationId, 30_000));

        var refunds = jdbc.queryForList("SELECT r.reason, r.amount, r.reservation_id FROM payment_refund r"
                + " JOIN payment p ON p.payment_id = r.payment_id WHERE p.order_type = 'RESERVATION' AND p.order_id = ?", reservationId);
        assertThat(refunds).hasSize(1);
        assertThat(refunds.getFirst()).containsEntry("reason", "ORDER_VOID").containsEntry("amount", 30_000)
                .containsEntry("reservation_id", reservationId);
        assertThat(jdbc.queryForObject("SELECT status FROM reservation WHERE reservation_id = ?", String.class, reservationId))
                .as("예매 상태는 그대로").isEqualTo("EXPIRED");
    }

    @Test
    void aPaymentThatAlreadyHasARefundIsNotRefundedAgain() {
        long reservationId = approvedPaymentFor("CANCELLED", 20_000);
        long paymentId = jdbc.queryForObject("SELECT payment_id FROM payment WHERE order_type = 'RESERVATION' AND order_id = ?",
                Long.class, reservationId);
        jdbc.update("INSERT INTO payment_refund (payment_id, reason, amount, fee, reservation_id) VALUES (?, 'CANCEL', 20000, 0, ?)",
                paymentId, reservationId);

        stateService.applyPaymentResult(approved(reservationId, 20_000));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund WHERE payment_id = ?", Integer.class, paymentId))
                .isEqualTo(1);
    }
}
