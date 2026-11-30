package com.popcon.entry.service;

import com.popcon.common.constant.Policy;
import com.popcon.entry.dto.EntryRows.ExpiredHold;
import com.popcon.entry.mapper.EntryTicketMapper;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.service.OrderPaymentService;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * [P] 유료 입장권 결제를 실제 MySQL로: 승인 메시지 반영(held → sold 한 번만), 거절은 held 반환,
 * 결제 중에는 포기·만료하지 않음(만료 대상 조회에서도 빠짐), 승인됐는데 선점이 끝났으면 ORDER_VOID 환불.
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
class EntryPaymentIntegrationTest {
    private static final String LOGIN = "entrypay" + Long.toString(System.nanoTime(), 36).substring(0, 6);

    @Autowired EntryTicketService service;
    @Autowired EntryTicketMapper mapper;
    @Autowired OrderPaymentService orderPayments;
    @Autowired JdbcTemplate jdbc;

    private long eventId;
    private long ticketTypeId;
    private long memberId;
    private final List<Long> paymentIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO event (title, normalized_title, category, sale_type, source, status, start_date,"
                + " end_date, booking_opens_at, booking_closes_at) VALUES ('결제 테스트', '결제테스트', 'POPUP',"
                + " 'ENTRY', 'INTERNAL', 'APPROVED', CURRENT_DATE, CURRENT_DATE + INTERVAL 7 DAY,"
                + " NOW() - INTERVAL 1 DAY, NOW() + INTERVAL 1 DAY)");
        eventId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO entry_ticket_type (event_id, name, price, total_qty, max_per_member)"
                + " VALUES (?, '일반', 15000, 10, 4)", eventId);
        ticketTypeId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO member (login_id, nickname, email_verified) VALUES (?, '입장권결제', 1)", LOGIN);
        memberId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @AfterEach
    void cleanUp() {
        for (long paymentId : paymentIds) {
            jdbc.update("DELETE FROM payment_refund WHERE payment_id = ?", paymentId);
            jdbc.update("DELETE FROM payment WHERE payment_id = ?", paymentId);
        }
        jdbc.update("DELETE FROM entry_hold WHERE ticket_type_id = ?", ticketTypeId);
        jdbc.update("DELETE FROM entry_ticket_type WHERE ticket_type_id = ?", ticketTypeId);
        jdbc.update("DELETE FROM event WHERE event_id = ?", eventId);
        jdbc.update("DELETE FROM notification WHERE member_id = ?", memberId);
        jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
    }

    @Test
    void 승인_메시지는_held를_sold로_한_번만_옮기고_결제_중에는_포기_만료하지_않는다() {
        EntryTicketService.HoldView hold = service.hold(memberId, ticketTypeId, 2);
        assertThat(hold.amount()).isEqualTo(30_000);
        assertThat(hold.confirmable()).isFalse(); // 유료는 결제로만 확정
        assertThatThrownBy(() -> service.confirm(memberId, hold.holdId())).hasMessageContaining("결제한 뒤");

        // 만료 시각이 지난 뒤의 만료 대상 조회 (실행 중인 다른 서버의 스케줄러와 겹치지 않게 DB 시각은 바꾸지 않는다)
        LocalDateTime later = LocalDateTime.now(Policy.ZONE).plusMinutes(Policy.ENTRY_HOLD_MINUTES + 1);
        assertThat(mapper.findExpiredHolds(later, 1000)).anyMatch(row -> row.holdId() == hold.holdId());
        long paymentId = payment(hold.holdId(), hold.amount(), "REQUESTED");
        List<ExpiredHold> expired = mapper.findExpiredHolds(later, 1000);
        assertThat(expired).noneMatch(row -> row.holdId() == hold.holdId());
        assertThatThrownBy(() -> service.release(memberId, hold.holdId())).hasMessageContaining("결제를 처리하고 있어요");

        jdbc.update("UPDATE payment SET status = 'APPROVED' WHERE payment_id = ?", paymentId);
        service.applyPaymentResult(hold.holdId(), true);
        service.applyPaymentResult(hold.holdId(), true);

        assertThat(holdStatus(hold.holdId())).isEqualTo("CONFIRMED");
        assertThat(qty("held_qty")).isZero();
        assertThat(qty("sold_qty")).isEqualTo(2);
        assertThat(orderPayments.status(OrderPaymentType.ENTRY, hold.holdId(), memberId).displayStatus())
                .isEqualTo("CONFIRMED");
    }

    @Test
    void 거절_메시지는_held를_돌려주고_승인됐는데_선점이_끝났으면_환불을_남긴다() {
        EntryTicketService.HoldView declined = service.hold(memberId, ticketTypeId, 1);
        payment(declined.holdId(), declined.amount(), "FAILED");
        service.applyPaymentResult(declined.holdId(), false);
        service.applyPaymentResult(declined.holdId(), false);
        assertThat(holdStatus(declined.holdId())).isEqualTo("RELEASED");
        assertThat(qty("held_qty")).isZero();
        assertThat(orderPayments.status(OrderPaymentType.ENTRY, declined.holdId(), memberId).displayStatus())
                .isEqualTo("FAILED");

        EntryTicketService.HoldView late = service.hold(memberId, ticketTypeId, 1);
        service.release(memberId, late.holdId());
        long latePayment = payment(late.holdId(), late.amount(), "APPROVED");
        service.applyPaymentResult(late.holdId(), true);
        service.applyPaymentResult(late.holdId(), true);
        assertThat(qty("sold_qty")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund WHERE payment_id = ? AND reason = 'ORDER_VOID'"
                + " AND amount = 15000", Integer.class, latePayment)).isEqualTo(1);
    }

    private String holdStatus(long holdId) {
        return jdbc.queryForObject("SELECT status FROM entry_hold WHERE hold_id = ?", String.class, holdId);
    }

    private int qty(String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM entry_ticket_type WHERE ticket_type_id = ?",
                Integer.class, ticketTypeId);
    }

    private long payment(long holdId, int amount, String status) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO payment (order_type, order_id, member_id, amount, status) VALUES ('ENTRY', ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, holdId);
            ps.setLong(2, memberId);
            ps.setInt(3, amount);
            ps.setString(4, status);
            return ps;
        }, keys);
        long paymentId = keys.getKey().longValue();
        paymentIds.add(paymentId);
        return paymentId;
    }
}
