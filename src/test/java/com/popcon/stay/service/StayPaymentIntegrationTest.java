package com.popcon.stay.service;

import com.popcon.common.constant.Policy;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.service.OrderPaymentService;
import com.popcon.stay.dto.StayDtos.ReservationResult;
import com.popcon.stay.dto.StayDtos.ReserveRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.ActiveProfiles;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * [B-04][B-05] 숙소 예약 결제를 실제 MySQL로: 결제 결과 메시지 반영(승인 한 번만 확정, 거절은 재고 반환),
 * 결제 중에는 만료·취소하지 않음, 결제한 예약 취소는 payment_refund(CANCEL) 한 건.
 * 결제 서버가 남기는 payment 행은 테스트가 직접 넣는다. 로컬 DB에서만 (POPCON_DB_INTEGRATION=true). 공유 원격 DB에서는 돌리지 않는다.
 */
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
        "popcon.search.engine-enabled=false",
})
@ActiveProfiles("local")
@Timeout(120)
class StayPaymentIntegrationTest {
    private static final String LOGIN = "staypay" + Long.toString(System.nanoTime(), 36).substring(0, 6);

    @Autowired StayBookingService bookingService;
    @Autowired OrderPaymentService orderPayments;
    @Autowired JdbcTemplate jdbc;

    private long memberId;
    private long stayId;
    private long roomTypeId;
    private LocalDate checkIn;
    private final List<Long> paymentIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        memberId = insert("INSERT INTO member (login_id, nickname, email_verified) VALUES ('" + LOGIN + "', '숙소결제', 1)");
        Long owner = jdbc.queryForObject("SELECT MIN(member_id) FROM member", Long.class);
        stayId = insert("INSERT INTO stay (owner_member_id, name, stay_type, address, status)"
                + " VALUES (" + owner + ", '결제 테스트 숙소', 'HOTEL', '테스트', 'APPROVED')");
        roomTypeId = insert("INSERT INTO room_type (stay_id, name, capacity, base_price, room_count)"
                + " VALUES (" + stayId + ", '결제 테스트 객실', 2, 50000, 3)");
        checkIn = LocalDate.now(Policy.ZONE).plusDays(20);
        for (LocalDate day = checkIn; day.isBefore(checkIn.plusDays(2)); day = day.plusDays(1)) {
            jdbc.update("INSERT INTO room_inventory (room_type_id, stay_date, total_qty, price) VALUES (?, ?, 3, 50000)",
                    roomTypeId, day);
        }
    }

    @AfterEach
    void cleanUp() {
        for (long paymentId : paymentIds) {
            jdbc.update("DELETE FROM payment_refund WHERE payment_id = ?", paymentId);
            jdbc.update("DELETE FROM payment WHERE payment_id = ?", paymentId);
        }
        jdbc.update("DELETE FROM stay_reservation_item WHERE room_type_id = ?", roomTypeId);
        jdbc.update("DELETE FROM stay_reservation WHERE stay_id = ?", stayId);
        jdbc.update("DELETE FROM room_inventory WHERE room_type_id = ?", roomTypeId);
        jdbc.update("DELETE FROM room_type WHERE room_type_id = ?", roomTypeId);
        jdbc.update("DELETE FROM stay WHERE stay_id = ?", stayId);
        jdbc.update("DELETE FROM notification WHERE member_id = ?", memberId);
        jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
    }

    @Test
    void 승인_메시지로_한_번만_확정하고_결제_중에는_만료_취소하지_않으며_취소하면_전액_환불을_남긴다() {
        ReservationResult reserved = reserve();
        assertThat(reserved.totalAmount()).isEqualTo(200_000); // 2박 × 2실 × 50,000원 (서버 계산)
        long id = reserved.stayReservationId();
        assertThat(orderPayments.status(OrderPaymentType.STAY, id, memberId).displayStatus()).isEqualTo("HOLDING");

        long paymentId = payment(id, reserved.totalAmount(), "REQUESTED");
        LocalDateTime later = LocalDateTime.now(Policy.ZONE).plusMinutes(Policy.STAY_PAYMENT_MINUTES + 1);
        assertThat(bookingService.expire(id, later)).isFalse();
        assertThatThrownBy(() -> bookingService.cancel(memberId, id)).hasMessageContaining("결제를 처리하고 있어요");
        assertThat(orderPayments.status(OrderPaymentType.STAY, id, memberId).displayStatus()).isEqualTo("CONFIRMING");

        jdbc.update("UPDATE payment SET status = 'APPROVED' WHERE payment_id = ?", paymentId);
        bookingService.applyPaymentResult(id, true);
        bookingService.applyPaymentResult(id, true);
        assertThat(status(id)).isEqualTo("CONFIRMED");
        assertThat(orderPayments.status(OrderPaymentType.STAY, id, memberId).displayStatus()).isEqualTo("CONFIRMED");
        assertThat(soldQty()).containsExactly(2, 2);

        assertThat(bookingService.cancel(memberId, id).status()).isEqualTo("CANCELLED");
        assertThat(soldQty()).containsExactly(0, 0);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund WHERE payment_id = ? AND reason = 'CANCEL'"
                + " AND amount = 200000 AND status = 'REQUESTED'", Integer.class, paymentId)).isEqualTo(1);
    }

    @Test
    void 결제_거절은_재고를_돌려주고_예약을_닫으며_같은_메시지가_다시_와도_한_번만_돌려준다() {
        ReservationResult reserved = reserve();
        long id = reserved.stayReservationId();
        payment(id, reserved.totalAmount(), "FAILED");

        bookingService.applyPaymentResult(id, false);
        bookingService.applyPaymentResult(id, false);

        assertThat(status(id)).isEqualTo("CANCELLED");
        assertThat(soldQty()).containsExactly(0, 0);
        assertThat(orderPayments.status(OrderPaymentType.STAY, id, memberId).displayStatus()).isEqualTo("FAILED");
    }

    @Test
    void 결제_기록이_없으면_결제_시간이_지난_예약을_만료하고_재고를_돌려준다() {
        long id = reserve().stayReservationId();
        LocalDateTime later = LocalDateTime.now(Policy.ZONE).plusMinutes(Policy.STAY_PAYMENT_MINUTES + 1).withNano(0);

        assertThat(bookingService.expire(id, later)).isTrue();
        assertThat(status(id)).isEqualTo("EXPIRED");
        assertThat(soldQty()).containsExactly(0, 0);
    }

    private ReservationResult reserve() {
        return bookingService.reserve(memberId, new ReserveRequest(stayId, roomTypeId, 2, checkIn, checkIn.plusDays(2),
                2, "홍길동", "010-1234-5678", null));
    }

    private String status(long id) {
        return jdbc.queryForObject("SELECT status FROM stay_reservation WHERE stay_reservation_id = ?", String.class, id);
    }

    private List<Integer> soldQty() {
        return jdbc.queryForList("SELECT sold_qty FROM room_inventory WHERE room_type_id = ? ORDER BY stay_date",
                Integer.class, roomTypeId);
    }

    private long payment(long orderId, int amount, String status) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO payment (order_type, order_id, member_id, amount, status) VALUES ('STAY', ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, orderId);
            ps.setLong(2, memberId);
            ps.setInt(3, amount);
            ps.setString(4, status);
            return ps;
        }, keys);
        long paymentId = keys.getKey().longValue();
        paymentIds.add(paymentId);
        return paymentId;
    }

    private long insert(String sql) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS), keys);
        return keys.getKey().longValue();
    }
}
