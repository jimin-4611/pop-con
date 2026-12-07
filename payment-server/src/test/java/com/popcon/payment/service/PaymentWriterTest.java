package com.popcon.payment.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.payment.mapper.OutboxMapper;
import com.popcon.payment.mapper.PaymentMapper;
import com.popcon.payment.mapper.PaymentMapper.HeldOrderRow;
import com.popcon.payment.mapper.PaymentMapper.PaymentRow;
import com.popcon.payment.mapper.RefundMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [F][B-04][P] 펀딩 후원·숙소 예약·입장권 결제: 금액은 주문 행, 본인·결제 대기·기한·모집 중 확인, 결과 메시지 종류 */
class PaymentWriterTest {
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 11, 27, 10, 15, 0);
    private static final long MEMBER = 3;

    private PaymentMapper payments;
    private OutboxMapper outbox;
    private RefundMapper refunds;
    private PaymentWriter writer;

    @BeforeEach
    void setUp() {
        payments = mock(PaymentMapper.class);
        outbox = mock(OutboxMapper.class);
        refunds = mock(RefundMapper.class);
        writer = new PaymentWriter(payments, outbox, refunds, new ObjectMapper());
    }

    private static LocalDateTime later() {
        return LocalDateTime.now(ZoneId.of("Asia/Seoul")).plusMinutes(5);
    }

    private static HeldOrderRow held(long orderId, String status, boolean pending, int amount, int recomputed,
                                     LocalDateTime expiresAt, boolean saleOpen) {
        return new HeldOrderRow(orderId, MEMBER, status, pending, amount, recomputed, expiresAt, saleOpen, CREATED);
    }

    @Test
    void 펀딩_후원은_후원_금액으로_결제하고_주문_키에_F를_붙인다() {
        when(payments.lockFundingPledge(eq(7L), any())).thenReturn(held(7, "PENDING", true, 45000, 45000, later(), true));

        PaymentWriter.Prepared prepared = writer.prepare(OrderType.FUNDING, 7, MEMBER);

        assertThat(prepared.existing()).isNull();
        assertThat(prepared.order().amount()).isEqualTo(45000);
        assertThat(prepared.order().orderKey()).isEqualTo("popcon-F7-20261127101500");
    }

    @Test
    void 숙소_예약은_예약_상세_합계와_총액이_다르면_결제하지_않는다() {
        when(payments.lockStayReservation(9L)).thenReturn(held(9, "PENDING", true, 200000, 180000, later(), true));

        assertThatThrownBy(() -> writer.prepare(OrderType.STAY, 9, MEMBER))
                .isInstanceOfSatisfying(PaymentException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void 화면이_보낸_금액이_주문_금액과_다르면_승인을_시작하지_않는다() {
        when(payments.lockEntryHold(4L)).thenReturn(held(4, "HOLD", true, 30000, 30000, later(), true));

        assertThatThrownBy(() -> writer.begin(OrderType.ENTRY, 4, MEMBER, "pk", "popcon-E4-20261127101500", 100))
                .isInstanceOfSatisfying(PaymentException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(payments, never()).insertPayment(anyString(), anyLong(), anyLong(), anyInt(), any());
    }

    @Test
    void 다른_회원의_주문은_찾을_수_없다고_답한다() {
        when(payments.lockEntryHold(4L)).thenReturn(new HeldOrderRow(4, 99, "HOLD", true, 30000, 30000, later(), true, CREATED));

        assertThatThrownBy(() -> writer.prepare(OrderType.ENTRY, 4, MEMBER))
                .isInstanceOfSatisfying(PaymentException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void 결제_기한이_지났거나_모집이_끝난_주문은_결제하지_않는다() {
        when(payments.lockStayReservation(9L))
                .thenReturn(held(9, "PENDING", true, 1000, 1000, LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusSeconds(1), true));
        when(payments.lockFundingPledge(eq(7L), any())).thenReturn(held(7, "PENDING", true, 1000, 1000, later(), false));

        assertThatThrownBy(() -> writer.prepare(OrderType.STAY, 9, MEMBER)).isInstanceOf(PaymentException.class);
        assertThatThrownBy(() -> writer.prepare(OrderType.FUNDING, 7, MEMBER))
                .isInstanceOf(PaymentException.class).hasMessageContaining("모집");
    }

    @Test
    void 결제_대기가_아닌_주문은_결제하지_않는다() {
        when(payments.lockEntryHold(4L)).thenReturn(held(4, "EXPIRED", false, 1000, 1000, later(), true));

        assertThatThrownBy(() -> writer.prepare(OrderType.ENTRY, 4, MEMBER))
                .isInstanceOf(PaymentException.class).hasMessageContaining("EXPIRED");
    }

    @Test
    void 이미_결제가_시작된_주문은_새로_시작하지_않는다() {
        PaymentRow existing = new PaymentRow(1, "FUNDING", 7, MEMBER, 45000, "UNKNOWN", null, CREATED);
        when(payments.lockFundingPledge(eq(7L), any())).thenReturn(held(7, "PENDING", true, 45000, 45000, later(), true));
        when(payments.findPayment("FUNDING", 7)).thenReturn(existing);

        PaymentWriter.Begin begin = writer.begin(OrderType.FUNDING, 7, MEMBER, null, null, null);

        assertThat(begin.started()).isFalse();
        assertThat(begin.payment()).isEqualTo(existing);
        verify(payments, never()).insertPayment(anyString(), anyLong(), anyLong(), anyInt(), any());
    }

    @Test
    void 처음_결제하면_서버_금액으로_REQUESTED_기록을_남긴다() {
        when(payments.lockStayReservation(9L)).thenReturn(held(9, "PENDING", true, 200000, 200000, later(), true));
        when(payments.findPayment("STAY", 9)).thenReturn(null,
                new PaymentRow(2, "STAY", 9, MEMBER, 200000, "REQUESTED", null, CREATED));

        PaymentWriter.Begin begin = writer.begin(OrderType.STAY, 9, MEMBER, null, null, null);

        assertThat(begin.started()).isTrue();
        verify(payments).insertPayment("STAY", 9, MEMBER, 200000, null);
    }

    @Test
    void 결과_메시지는_주문_종류별_아웃박스_종류로_남긴다() {
        PaymentRow payment = new PaymentRow(5, "ENTRY", 4, MEMBER, 30000, "REQUESTED", null, CREATED);
        when(payments.completePayment(5, "APPROVED", "tid", null)).thenReturn(1);

        assertThat(writer.complete(payment, true, "tid", null)).isTrue();

        verify(outbox).insertOutbox(eq(4L), eq("ENTRY_PAYMENT_RESULT"), contains("\"type\":\"ENTRY\""));
    }

    @Test
    void 실패로_닫은_결제에_승인이_늦게_오면_전액_환불을_요청하고_결과_메시지는_보내지_않는다() {
        PaymentRow payment = new PaymentRow(5, "RESERVATION", 12, MEMBER, 30000, "UNKNOWN", "tgen_pk1", CREATED);
        when(payments.completePayment(5, "APPROVED", "tgen_pk1", null)).thenReturn(0);
        when(payments.lockPaymentStatus(5)).thenReturn("FAILED");
        when(refunds.insertVoidRefund(5)).thenReturn(1);

        assertThat(writer.complete(payment, true, "tgen_pk1", null)).isFalse();

        verify(payments).recordLateApprovalTid(5, "tgen_pk1");
        verify(refunds).insertVoidRefund(5);
        verify(outbox, never()).insertOutbox(anyLong(), anyString(), anyString());
    }

    @Test
    void 이미_승인으로_확정된_결제에_승인이_또_오면_환불하지_않는다() {
        PaymentRow payment = new PaymentRow(5, "RESERVATION", 12, MEMBER, 30000, "REQUESTED", "tgen_pk1", CREATED);
        when(payments.completePayment(5, "APPROVED", "tgen_pk1", null)).thenReturn(0);
        when(payments.lockPaymentStatus(5)).thenReturn("APPROVED");

        assertThat(writer.complete(payment, true, "tgen_pk1", null)).isFalse();

        verify(refunds, never()).insertVoidRefund(anyLong());
    }

    @Test
    void 이미_확정된_결제에_거절이_또_오면_아무것도_안_한다() {
        PaymentRow payment = new PaymentRow(5, "RESERVATION", 12, MEMBER, 30000, "UNKNOWN", "tgen_pk1", CREATED);
        when(payments.completePayment(5, "FAILED", null, "거절")).thenReturn(0);

        assertThat(writer.complete(payment, false, null, "거절")).isFalse();

        verify(payments, never()).lockPaymentStatus(anyLong());
        verify(refunds, never()).insertVoidRefund(anyLong());
    }

    @Test
    void 늦은_승인에_PG_거래_ID가_없으면_PG_취소_없이_끝나는_환불을_남기지_않는다() {
        PaymentRow payment = new PaymentRow(5, "ENTRY", 4, MEMBER, 30000, "UNKNOWN", null, CREATED);
        when(payments.completePayment(5, "APPROVED", null, null)).thenReturn(0);
        when(payments.lockPaymentStatus(5)).thenReturn("FAILED");

        assertThat(writer.complete(payment, true, null, null)).isFalse();

        verify(payments, never()).recordLateApprovalTid(anyLong(), any());
        verify(refunds, never()).insertVoidRefund(anyLong());
    }

    @Test
    void 주문_종류_값이_없으면_예매로_보고_모르는_값은_거절한다() {
        assertThat(OrderType.parse(null)).isEqualTo(OrderType.RESERVATION);
        assertThat(OrderType.parse("STAY")).isEqualTo(OrderType.STAY);
        assertThatThrownBy(() -> OrderType.parse("GIFT")).isInstanceOf(PaymentException.class);
    }
}
