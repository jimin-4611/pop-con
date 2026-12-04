package com.popcon.ticketing.messaging;

import com.popcon.ticketing.config.PaymentMessagingConfig;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.GetResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-08] 결제 결과 DLQ를 결과 큐로 다시 보낸다: 발행과 ACK를 함께 커밋하고, 시작할 때 있던 수만큼만 옮긴다 */
class PaymentResultDeadLetterRedriverTest {
    private static final String DLQ = PaymentMessagingConfig.DEAD_LETTER_QUEUE;

    private Channel channel;
    private PaymentResultDeadLetterRedriver redriver;

    @BeforeEach
    void setUp() {
        channel = mock(Channel.class);
        redriver = new PaymentResultDeadLetterRedriver(mock(ConnectionFactory.class));
    }

    private static GetResponse message(long tag, Map<String, Object> headers) {
        AMQP.BasicProperties props = new AMQP.BasicProperties.Builder().messageId("m" + tag).headers(headers).build();
        byte[] body = ("{\"orderId\":" + tag + "}").getBytes(StandardCharsets.UTF_8);
        return new GetResponse(new Envelope(tag, false, PaymentMessagingConfig.DEAD_LETTER_EXCHANGE,
                PaymentMessagingConfig.ROUTING_KEY), props, body, 0);
    }

    @Test
    void DLQ의_메시지를_결과_큐로_보내고_발행과_ACK를_함께_커밋한다() throws Exception {
        GetResponse first = message(1, null);
        GetResponse second = message(2, null);
        when(channel.messageCount(DLQ)).thenReturn(2L);
        when(channel.basicGet(DLQ, false)).thenReturn(first, second);

        assertThat(redriver.redrive(channel)).isEqualTo(2);

        InOrder order = inOrder(channel);
        order.verify(channel).txSelect();
        order.verify(channel).basicPublish(PaymentMessagingConfig.EXCHANGE, PaymentMessagingConfig.ROUTING_KEY,
                first.getProps(), first.getBody());
        order.verify(channel).basicAck(1L, false);
        order.verify(channel).txCommit();
        order.verify(channel).basicPublish(PaymentMessagingConfig.EXCHANGE, PaymentMessagingConfig.ROUTING_KEY,
                second.getProps(), second.getBody());
        order.verify(channel).basicAck(2L, false);
        order.verify(channel).txCommit();
    }

    @Test
    void 시작할_때_DLQ에_있던_수만큼만_옮긴다() throws Exception {
        when(channel.messageCount(DLQ)).thenReturn(1L);
        when(channel.basicGet(DLQ, false)).thenReturn(message(1, null), message(2, null));

        assertThat(redriver.redrive(channel)).isEqualTo(1);
        verify(channel, times(1)).basicGet(DLQ, false);
    }

    @Test
    void DLQ가_비어_있으면_아무것도_하지_않는다() throws Exception {
        when(channel.messageCount(DLQ)).thenReturn(0L);

        assertThat(redriver.redrive(channel)).isZero();
        verify(channel, never()).basicGet(anyString(), anyBoolean());
        verify(channel, never()).txSelect();
    }

    @Test
    void 발행에_실패하면_ACK하지_않아_DLQ에_남는다() throws Exception {
        when(channel.messageCount(DLQ)).thenReturn(1L);
        when(channel.basicGet(DLQ, false)).thenReturn(message(1, null));
        doThrow(new IOException("broker down")).when(channel)
                .basicPublish(anyString(), anyString(), any(AMQP.BasicProperties.class), any(byte[].class));

        try {
            redriver.redrive(channel);
        } catch (IOException expected) {
        }
        verify(channel, never()).basicAck(anyLong(), anyBoolean());
        verify(channel, never()).txCommit();
    }

    @Test
    void 결과_큐에서_죽은_횟수를_x_death_헤더에서_읽는다() {
        Map<String, Object> headers = Map.of("x-death", List.of(
                Map.of("queue", "other.queue", "count", 9L),
                Map.of("queue", PaymentMessagingConfig.RESULT_QUEUE, "count", 6L)));

        assertThat(PaymentResultDeadLetterRedriver.deathCount(headers)).isEqualTo(6);
        assertThat(PaymentResultDeadLetterRedriver.deathCount(null)).isZero();
        assertThat(PaymentResultDeadLetterRedriver.deathCount(Map.of())).isZero();
    }

    @Test
    void 연결이_안_되면_예외를_밖으로_내지_않는다() throws Exception {
        ConnectionFactory broken = mock(ConnectionFactory.class);
        when(broken.createConnection()).thenThrow(new org.springframework.amqp.AmqpConnectException(new IOException("refused")));

        new PaymentResultDeadLetterRedriver(broken).redrive();
        verify(broken).createConnection();
        verify(channel, never()).basicGet(eq(DLQ), anyBoolean());
    }
}
