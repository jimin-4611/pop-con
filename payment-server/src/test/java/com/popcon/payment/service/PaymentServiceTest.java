package com.popcon.payment.service;

import com.popcon.payment.mapper.PaymentMapper;
import com.popcon.payment.mapper.PaymentMapper.PaymentRow;
import com.popcon.payment.pg.PgClient;
import com.popcon.payment.pg.PgClient.PgResult;
import com.popcon.payment.pg.PgClient.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-07] 토스 결제 승인 흐름: 결제창 인증 없는 승인 거부, 승인 요청이 PG에 닿지 못한 건의 재승인 */
class PaymentServiceTest {
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 11, 27, 10, 15, 0);
    private static final PaymentRow PAYMENT =
            new PaymentRow(1, PaymentWriter.RESERVATION, 12, 3, 30000, "UNKNOWN", "tgen_pk1", CREATED);
    private static final String KEY = "popcon-R12-20261127101500";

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
        assertThat(PaymentWriter.orderKey(PaymentWriter.TRANSFER, 5, CREATED)).isEqualTo("popcon-T5-20261127101500");
    }

    @Test
    void 결제창_인증_없이는_토스_승인을_시작하지_않는다() {
        assertThatThrownBy(() -> service.pay(PaymentWriter.RESERVATION, 12, 3, null, KEY, 30000))
                .isInstanceOf(PaymentException.class);
        verify(writer, never()).begin(anyString(), any(Long.class), any(Long.class), any(), any(), any());
    }

    @Test
    void 인증만_되고_승인되지_않은_결제는_재확인에서_다시_승인한다() {
        when(mapper.findUnresolved(any(), anyInt())).thenReturn(List.of(PAYMENT));
        when(pg.inquire(KEY, "tgen_pk1")).thenReturn(new PgResult(Status.AUTHORIZED, "tgen_pk1", "tgen_pk1", null, KEY));
        when(pg.confirm(KEY, "tgen_pk1", 30000)).thenReturn(new PgResult(Status.APPROVED, "tgen_pk1", "tgen_pk1", null, KEY));
        when(writer.complete(PAYMENT, true, "tgen_pk1", null)).thenReturn(true);

        service.recheckUnresolved();

        verify(pg).confirm(KEY, "tgen_pk1", 30000);
        verify(writer).complete(PAYMENT, true, "tgen_pk1", null);
    }
}
