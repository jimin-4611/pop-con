package com.popcon.payment.service;

import com.popcon.payment.mapper.RefundMapper;
import com.popcon.payment.mapper.RefundMapper.RefundRow;
import com.popcon.payment.pg.PgClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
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

/**
 * [T-10] 환불 처리: 한 건마다 짧은 트랜잭션으로 PG를 부르고, 끝난 건은 바로 커밋한다.
 * 실패한 건은 정해진 간격마다 몇 건만 다시 부르고, 재시도를 다 쓴 건은 주기적으로 오류 로그로 알린다
 */
class RefundProcessorTest {
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 11, 27, 10, 15, 0);

    private RefundMapper mapper;
    private PgClient pg;
    private PlatformTransactionManager transactions;
    private RefundProcessor processor;
    private MutableClock clock;

    @BeforeEach
    void setUp() {
        mapper = mock(RefundMapper.class);
        pg = mock(PgClient.class);
        transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        clock = new MutableClock(Instant.parse("2026-12-05T01:00:00Z"));
        processor = new RefundProcessor(mapper, pg, transactions, clock);
    }

    private List<RefundRow> lock(long afterId) {
        return mapper.lockFresh(afterId, 1);
    }

    private List<RefundRow> lockRetry() {
        return mapper.lockRetry(any(), eq(1), eq(RefundProcessor.RETRY_BASE_SECONDS), eq(RefundProcessor.MAX_ATTEMPTS));
    }

    private static RefundRow row(long refundId) {
        return new RefundRow(refundId, "RESERVATION", 100 + refundId, 1000, 0, "tid-" + refundId, CREATED);
    }

    private static RefundRow failedRow(long refundId, int attempts) {
        return new RefundRow(refundId, "RESERVATION", 100 + refundId, 1000, attempts, "tid-" + refundId, CREATED);
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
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
        // 새 건 2건 + 빈 조회 1번 + 실패 건 재시도 조회 1번 (비어 있음)
        verify(transactions, times(4)).commit(any());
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

    @Test
    void 오래된_실패_건은_PG가_계속_실패해도_간격마다_한_번만_다시_부른다() {
        when(lockRetry()).thenReturn(List.of(failedRow(7, 3)), List.of());
        when(pg.cancel(anyString(), eq("tid-7"), anyString(), anyInt())).thenThrow(new IllegalStateException("PG 시간 초과"));

        processor.processRequested();
        // 2초 간격 실행이 계속돼도 RETRY_INTERVAL 안에서는 실패한 건을 다시 고르지 않는다
        for (int i = 0; i < 25; i++) {
            clock.advance(Duration.ofSeconds(2));
            processor.processRequested();
        }

        verify(pg, times(1)).cancel(anyString(), eq("tid-7"), anyString(), anyInt());
        verify(mapper, times(1)).markFailed(eq(7L), anyString());
    }

    @Test
    void 간격이_지나면_실패한_건을_다시_고른다() {
        when(lockRetry()).thenReturn(List.of());

        processor.processRequested();
        clock.advance(RefundProcessor.RETRY_INTERVAL.minusSeconds(1));
        processor.processRequested();
        verify(mapper, times(1)).lockRetry(any(), anyInt(), anyInt(), anyInt());

        clock.advance(Duration.ofSeconds(1));
        processor.processRequested();
        verify(mapper, times(2)).lockRetry(any(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void 한_번에_다시_부르는_실패_건은_정해진_수까지이고_이번_실행에서_다룬_건은_뺀다() {
        when(lock(0L)).thenReturn(List.of(row(1)));
        when(lock(1L)).thenReturn(List.of());
        when(pg.cancel(anyString(), anyString(), anyString(), anyInt())).thenThrow(new IllegalStateException("PG 시간 초과"));
        long[] next = {10};
        when(lockRetry()).thenAnswer(invocation -> List.of(failedRow(next[0]++, 1)));

        processor.processRequested();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> excluded = ArgumentCaptor.forClass(List.class);
        verify(mapper, times(RefundProcessor.RETRY_BATCH_SIZE)).lockRetry(excluded.capture(), anyInt(), anyInt(), anyInt());
        assertThat(excluded.getAllValues().getFirst()).containsExactly(1L);
        assertThat(excluded.getAllValues().getLast()).containsExactly(1L, 10L, 11L, 12L, 13L);
    }

    @Test
    void 재시도를_다_쓴_환불은_주기적으로_오류_로그로_알린다() {
        when(mapper.countExhausted(RefundProcessor.MAX_ATTEMPTS)).thenReturn(3);
        when(mapper.findExhaustedIds(RefundProcessor.MAX_ATTEMPTS, RefundProcessor.EXHAUSTED_LOG_LIMIT))
                .thenReturn(List.of(4L, 5L, 6L));

        processor.processRequested();
        clock.advance(Duration.ofSeconds(2));
        processor.processRequested();
        verify(mapper, times(1)).countExhausted(RefundProcessor.MAX_ATTEMPTS);
        verify(mapper, times(1)).findExhaustedIds(RefundProcessor.MAX_ATTEMPTS, RefundProcessor.EXHAUSTED_LOG_LIMIT);

        clock.advance(RefundProcessor.EXHAUSTED_CHECK_INTERVAL);
        processor.processRequested();
        verify(mapper, times(2)).countExhausted(RefundProcessor.MAX_ATTEMPTS);
    }

    @Test
    void 재시도를_다_쓴_환불이_없으면_목록을_읽지_않는다() {
        processor.processRequested();

        verify(mapper).countExhausted(RefundProcessor.MAX_ATTEMPTS);
        verify(mapper, never()).findExhaustedIds(anyInt(), anyInt());
    }

    @Test
    void 마지막_시도는_요청_후_약_68분이다() {
        long lastAttemptSeconds = RefundProcessor.RETRY_BASE_SECONDS * ((1L << (RefundProcessor.MAX_ATTEMPTS - 1)) - 1);

        assertThat(Duration.ofSeconds(lastAttemptSeconds).toMinutes()).isEqualTo(68);
    }
}
