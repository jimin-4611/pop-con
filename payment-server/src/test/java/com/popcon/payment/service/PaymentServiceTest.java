package com.popcon.payment.service;

import com.popcon.payment.mapper.PaymentMapper;
import com.popcon.payment.mapper.PaymentMapper.PaymentRow;
import com.popcon.payment.pg.PgClient;
import com.popcon.payment.pg.PgClient.PgResult;
import com.popcon.payment.pg.PgClient.Status;
import com.popcon.payment.pg.TossPgClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * [T-07] 토스 결제 승인 흐름: 결제창 인증 없는 승인 거부, 승인 요청이 PG에 닿지 못한 건의 재승인,
 * 정해지지 않은 건의 재확인 순번 돌리기와 최대 재확인 시간
 */
class PaymentServiceTest {
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 11, 27, 10, 15, 0);
    private static final PaymentRow PAYMENT =
            new PaymentRow(1, "RESERVATION", 12, 3, 30000, "UNKNOWN", "tgen_pk1", CREATED);
    private static final String KEY = "popcon-R12-20261127101500";
    private static final long MAX_SECONDS = PaymentService.MAX_UNRESOLVED.toSeconds();

    private PaymentWriter writer;
    private PaymentMapper mapper;
    private PgClient pg;
    private PaymentService service;

    @BeforeEach
    void setUp() {
        writer = mock(PaymentWriter.class);
        mapper = mock(PaymentMapper.class);
        pg = mock(PgClient.class);
        when(pg.requiresPaymentKey()).thenReturn(true);
        service = new PaymentService(writer, mapper, pg);
    }

    @Test
    void 주문_키는_종류_ID_생성시각으로_만든다() {
        assertThat(PaymentWriter.orderKey(PAYMENT)).isEqualTo(KEY);
        assertThat(PaymentWriter.orderKey(OrderType.TRANSFER, 5, CREATED)).isEqualTo("popcon-T5-20261127101500");
    }

    @Test
    void 결제창_인증_없이는_토스_승인을_시작하지_않는다() {
        assertThatThrownBy(() -> service.pay(OrderType.RESERVATION, 12, 3, null, KEY, 30000))
                .isInstanceOf(PaymentException.class);
        verify(writer, never()).begin(any(OrderType.class), any(Long.class), any(Long.class), any(), any(), any());
    }

    @Test
    void 인증만_되고_승인되지_않은_결제는_재확인에서_다시_승인한다() {
        when(mapper.findUnresolved(any(), any(), anyInt())).thenReturn(List.of(PAYMENT));
        when(pg.inquire(KEY, "tgen_pk1")).thenReturn(new PgResult(Status.AUTHORIZED, "tgen_pk1", "tgen_pk1", null, KEY));
        when(pg.confirm(KEY, "tgen_pk1", 30000)).thenReturn(new PgResult(Status.APPROVED, "tgen_pk1", "tgen_pk1", null, KEY));
        when(writer.complete(PAYMENT, true, "tgen_pk1", null)).thenReturn(true);

        service.recheckUnresolved();

        verify(pg).confirm(KEY, "tgen_pk1", 30000);
        verify(writer).complete(PAYMENT, true, "tgen_pk1", null);
    }

    private void startPayment() {
        PaymentRow requested = new PaymentRow(1, "RESERVATION", 12, 3, 30000, "REQUESTED", "tgen_pk1", CREATED);
        when(writer.begin(OrderType.RESERVATION, 12, 3, "tgen_pk1", KEY, 30000))
                .thenReturn(new PaymentWriter.Begin(true, requested));
        when(mapper.findPaymentById(1)).thenReturn(requested);
    }

    @Test
    void 승인_결과가_IN_PROGRESS면_실패로_닫지_않고_재확인에_맡긴다() {
        startPayment();
        when(pg.confirm(KEY, "tgen_pk1", 30000)).thenReturn(new PgResult(Status.AUTHORIZED, "tgen_pk1", "tgen_pk1", null, KEY));

        assertThat(service.pay(OrderType.RESERVATION, 12, 3, "tgen_pk1", KEY, 30000)).isEqualTo("REQUESTED");

        verify(writer, never()).complete(any(), anyBoolean(), any(), any());
    }

    @Test
    void 승인_거절_뒤_조회도_실패하면_UNKNOWN으로_남긴다() {
        startPayment();
        when(pg.confirm(KEY, "tgen_pk1", 30000)).thenThrow(new IllegalStateException("토스 승인 거절 뒤 조회 실패, 결과 불명확"));

        service.pay(OrderType.RESERVATION, 12, 3, "tgen_pk1", KEY, 30000);

        verify(writer).markUnknown(1);
        verify(writer, never()).complete(any(), anyBoolean(), any(), any());
    }

    @Test
    void 재확인은_진행_중인_승인의_최대_소요_시간보다_늦게_시작한다() {
        assertThat(PaymentService.RECHECK_AFTER_SECONDS).isGreaterThan((int) TossPgClient.MAX_CONFIRM_DURATION.toSeconds());
    }

    @Test
    void 재확인이_예외로_끝나도_수정_시각을_올려_다른_건이_차례를_받는다() {
        when(mapper.findUnresolved(any(), any(), anyInt())).thenReturn(List.of(PAYMENT));
        when(pg.inquire(KEY, "tgen_pk1")).thenThrow(new IllegalStateException("PG 연결 실패"));

        service.recheckUnresolved();

        verify(mapper).touchUnresolved(1, MAX_SECONDS);
        verify(writer, never()).complete(any(), anyBoolean(), any(), any());
    }

    @Test
    void PG가_아직_처리_중이면_결과를_정하지_않고_수정_시각만_올린다() {
        when(mapper.findUnresolved(any(), any(), anyInt())).thenReturn(List.of(PAYMENT));
        when(pg.inquire(KEY, "tgen_pk1")).thenReturn(new PgResult(Status.PROCESSING, "tgen_pk1", "tgen_pk1", null, KEY));

        service.recheckUnresolved();

        verify(mapper).touchUnresolved(1, MAX_SECONDS);
        verify(writer, never()).complete(any(), anyBoolean(), any(), any());
    }

    @Test
    void 결과를_정한_건은_수정_시각을_따로_올리지_않는다() {
        when(mapper.findUnresolved(any(), any(), anyInt())).thenReturn(List.of(PAYMENT));
        when(pg.inquire(KEY, "tgen_pk1")).thenReturn(new PgResult(Status.APPROVED, "tgen_pk1", "tgen_pk1", null, KEY));

        service.recheckUnresolved();

        verify(writer).complete(PAYMENT, true, "tgen_pk1", null);
        verify(mapper, never()).touchUnresolved(anyLong(), anyLong());
    }

    @Test
    void 재확인은_요청_후_최대_시간_안의_건만_고른다() {
        service.recheckUnresolved();

        ArgumentCaptor<LocalDateTime> before = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> giveUpBefore = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(mapper).findUnresolved(before.capture(), giveUpBefore.capture(), eq(PaymentService.RECHECK_BATCH_SIZE));
        assertThat(Duration.between(giveUpBefore.getValue(), before.getValue()))
                .isEqualTo(PaymentService.MAX_UNRESOLVED.minusSeconds(PaymentService.RECHECK_AFTER_SECONDS));
        verify(mapper).findExpiredUnresolved(giveUpBefore.getValue(), MAX_SECONDS, PaymentService.RECHECK_BATCH_SIZE);
    }

    @Test
    void 최대_시간이_지나도_정해지지_않으면_마지막으로_묻고_재확인을_멈춘다() {
        when(mapper.findExpiredUnresolved(any(), anyLong(), anyInt())).thenReturn(List.of(PAYMENT));
        when(pg.inquire(KEY, "tgen_pk1")).thenReturn(new PgResult(Status.PROCESSING, "tgen_pk1", "tgen_pk1", null, KEY));

        service.recheckUnresolved();

        verify(pg).inquire(KEY, "tgen_pk1");
        verify(mapper).markGivenUp(1, MAX_SECONDS);
        verify(mapper, never()).touchUnresolved(anyLong(), anyLong());
        verify(writer, never()).complete(any(), anyBoolean(), any(), any());
    }

    @Test
    void 최대_시간이_지난_건도_마지막_재확인에서_정해지면_멈춤으로_표시하지_않는다() {
        when(mapper.findExpiredUnresolved(any(), anyLong(), anyInt())).thenReturn(List.of(PAYMENT));
        when(pg.inquire(KEY, "tgen_pk1")).thenReturn(new PgResult(Status.DECLINED, "tgen_pk1", null, "거절", KEY));

        service.recheckUnresolved();

        verify(writer).complete(PAYMENT, false, "tgen_pk1", "거절");
        verify(mapper, never()).markGivenUp(anyLong(), anyLong());
    }
}
