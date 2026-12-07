package com.popcon.ticketing.messaging;

import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper;
import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper.RequestOutboxRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * [T-07] 결제 요청 아웃박스 발행: 실패하면 간격을 두 배씩 늘려 작은 묶음으로 다시 시도하고, 성공하면 바로 원래대로 돌아간다.
 * 시도 횟수를 다 쓴 요청은 고르지 않는다. 잠금은 READ COMMITTED 트랜잭션으로 한다
 */
@ExtendWith(OutputCaptureExtension.class)
class PaymentRequestOutboxPublisherTest {
    private static final int MAX = PaymentRequestOutboxPublisher.MAX_ATTEMPTS;

    private PaymentRequestOutboxMapper mapper;
    private RabbitTemplate rabbit;
    private PlatformTransactionManager transactions;
    private MutableClock clock;
    private PaymentRequestOutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        mapper = mock(PaymentRequestOutboxMapper.class);
        rabbit = mock(RabbitTemplate.class);
        transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        clock = new MutableClock(Instant.parse("2026-12-05T01:00:00Z"));
        publisher = new PaymentRequestOutboxPublisher(mapper, rabbit, transactions, clock);
        when(mapper.lockPendingRequests(anyInt(), anyInt())).thenReturn(List.of(row(1, 0), row(2, 0)));
    }

    private static RequestOutboxRow row(long outboxId, int attempts) {
        return new RequestOutboxRow(outboxId, 100 + outboxId, "{\"orderId\":" + (100 + outboxId) + "}", attempts);
    }

    private void brokerDown() {
        when(rabbit.invoke(any())).thenThrow(new AmqpConnectException(new IOException("refused")));
    }

    @Test
    void 잠금과_발행은_READ_COMMITTED_트랜잭션으로_한다() {
        publisher.publishPendingRequests();

        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactions).getTransaction(definition.capture());
        assertThat(definition.getValue().getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Test
    void 시도_횟수를_다_쓴_요청은_고르지_않는다() {
        publisher.publishPendingRequests();

        verify(mapper).lockPendingRequests(PaymentRequestOutboxPublisher.BATCH_SIZE, MAX);
        verify(mapper).markPublished(List.of(1L, 2L));
    }

    @Test
    void 발행이_실패하면_간격이_지나기_전에는_다시_잡지_않는다() {
        brokerDown();

        publisher.publishPendingRequests();
        verify(mapper).markFailed(anyList(), anyString());

        clock.advance(Duration.ofMillis(900));
        publisher.publishPendingRequests();
        verify(mapper, times(1)).lockPendingRequests(anyInt(), anyInt());

        clock.advance(Duration.ofMillis(100));
        publisher.publishPendingRequests();
        verify(mapper, times(2)).lockPendingRequests(anyInt(), anyInt());

        // 두 번째 실패 뒤에는 2초를 기다린다
        clock.advance(Duration.ofMillis(1_900));
        publisher.publishPendingRequests();
        verify(mapper, times(2)).lockPendingRequests(anyInt(), anyInt());
    }

    @Test
    void 실패_중에는_작은_묶음으로_시험하고_성공하면_원래_묶음으로_돌아간다() {
        brokerDown();
        publisher.publishPendingRequests();
        clock.advance(Duration.ofSeconds(1));
        doReturn(null).when(rabbit).invoke(any());

        publisher.publishPendingRequests();
        verify(mapper).lockPendingRequests(PaymentRequestOutboxPublisher.PROBE_BATCH_SIZE, MAX);

        publisher.publishPendingRequests();
        verify(mapper, times(2)).lockPendingRequests(PaymentRequestOutboxPublisher.BATCH_SIZE, MAX);
    }

    @Test
    void 보낼_요청이_없으면_발행하지_않고_간격도_두지_않는다() {
        when(mapper.lockPendingRequests(anyInt(), anyInt())).thenReturn(List.of());

        publisher.publishPendingRequests();
        publisher.publishPendingRequests();

        verify(rabbit, never()).invoke(any());
        verify(mapper, times(2)).lockPendingRequests(PaymentRequestOutboxPublisher.BATCH_SIZE, MAX);
    }

    @Test
    void 간격은_두_배씩_늘고_최대값에서_멈춘다() {
        assertThat(PaymentRequestOutboxPublisher.backoff(1)).isEqualTo(Duration.ofSeconds(1));
        assertThat(PaymentRequestOutboxPublisher.backoff(2)).isEqualTo(Duration.ofSeconds(2));
        assertThat(PaymentRequestOutboxPublisher.backoff(5)).isEqualTo(Duration.ofSeconds(16));
        assertThat(PaymentRequestOutboxPublisher.backoff(6)).isEqualTo(PaymentRequestOutboxPublisher.RETRY_MAX);
        assertThat(PaymentRequestOutboxPublisher.backoff(1_000)).isEqualTo(PaymentRequestOutboxPublisher.RETRY_MAX);
    }

    @Test
    void 마지막_시도까지_실패한_요청은_오류_로그로_알린다(CapturedOutput output) {
        when(mapper.lockPendingRequests(anyInt(), anyInt())).thenReturn(List.of(row(1, MAX - 1), row(2, 0)));
        brokerDown();

        publisher.publishPendingRequests();

        assertThat(output).contains("결제 요청 발행이 " + MAX + "번 실패해 더 보내지 않음").contains("orderIds=[101]");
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
}
