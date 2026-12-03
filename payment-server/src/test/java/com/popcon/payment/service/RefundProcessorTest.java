package com.popcon.payment.service;

import com.popcon.payment.mapper.RefundMapper;
import com.popcon.payment.mapper.RefundMapper.RefundRow;
import com.popcon.payment.pg.PgClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-10] 환불 처리: 한 건마다 짧은 트랜잭션으로 PG를 부르고, 끝난 건은 바로 커밋한다 */
class RefundProcessorTest {
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 11, 27, 10, 15, 0);

    private RefundMapper mapper;
    private PgClient pg;
    private PlatformTransactionManager transactions;
    private RefundProcessor processor;

    @BeforeEach
    void setUp() {
        mapper = mock(RefundMapper.class);
        pg = mock(PgClient.class);
        transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        processor = new RefundProcessor(mapper, pg, transactions);
    }

    private List<RefundRow> lock(long afterId) {
        return mapper.lockRequested(afterId, 1, RefundProcessor.RETRY_BASE_SECONDS, RefundProcessor.MAX_ATTEMPTS);
    }

    private static RefundRow row(long refundId) {
        return new RefundRow(refundId, "RESERVATION", 100 + refundId, 1000, 0, "tid-" + refundId, CREATED);
    }

    @Test
    void 앞_건의_DONE은_다음_건의_PG_호출_전에_커밋된다() {
        when(lock(0L)).thenReturn(List.of(row(1)));
        when(lock(1L)).thenReturn(List.of(row(2)));
        when(lock(2L)).thenReturn(List.of());
        when(pg.cancel(anyString(), anyString(), anyString(), anyInt())).thenReturn("cancel-tid");

        processor.processRequested();

        InOrder order = inOrder(pg, mapper, transactions);
        order.verify(pg).cancel(anyString(), eq("tid-1"), eq("RF-1"), eq(1000));
        order.verify(mapper).markDone(1L, "cancel-tid");
        order.verify(transactions).commit(any());
        order.verify(pg).cancel(anyString(), eq("tid-2"), eq("RF-2"), eq(1000));
        order.verify(mapper).markDone(2L, "cancel-tid");
        order.verify(transactions).commit(any());
    }

    @Test
    void 실패한_건은_REQUESTED로_남기고_같은_실행에서_다시_집지_않는다() {
        when(lock(0L)).thenReturn(List.of(row(1)));
        when(lock(1L)).thenReturn(List.of(row(2)));
        when(lock(2L)).thenReturn(List.of());
        when(pg.cancel(anyString(), eq("tid-1"), anyString(), anyInt())).thenThrow(new IllegalStateException("PG 시간 초과"));
        when(pg.cancel(anyString(), eq("tid-2"), anyString(), anyInt())).thenReturn("cancel-tid");

        processor.processRequested();

        verify(pg, times(1)).cancel(anyString(), eq("tid-1"), anyString(), anyInt());
        verify(mapper).markFailed(eq(1L), anyString());
        verify(mapper).markDone(2L, "cancel-tid");
        verify(transactions, times(3)).commit(any());
    }

    @Test
    void PG_거래가_없는_결제는_PG를_부르지_않고_환불을_끝낸다() {
        when(lock(0L)).thenReturn(List.of(new RefundRow(1, "RESERVATION", 101, 1000, 0, null, CREATED)));
        when(lock(1L)).thenReturn(List.of());

        processor.processRequested();

        verify(pg, never()).cancel(any(), any(), any(), anyInt());
        verify(mapper).markDone(1L, null);
        verify(mapper, never()).markFailed(anyLong(), anyString());
    }
}
