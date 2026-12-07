package com.popcon.ticketing.messaging;

import com.popcon.ticketing.config.PaymentMessagingConfig;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.GetResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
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

/**
 * [T-08] 결제 결과 DLQ를 결과 큐로 다시 보낸다: 발행과 ACK를 함께 커밋하고, 시작할 때 있던 수만큼만 옮긴다.
 * 다시 보낼 때마다 자체 헤더로 횟수를 세어 경보한다 (x-death는 보조)
 */
@ExtendWith(OutputCaptureExtension.class)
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
        order.verify(channel).basicPublish(eq(PaymentMessagingConfig.EXCHANGE), eq(PaymentMessagingConfig.ROUTING_KEY),
                any(AMQP.BasicProperties.class), eq(first.getBody()));
        order.verify(channel).basicAck(1L, false);
        order.verify(channel).txCommit();
        order.verify(channel).basicPublish(eq(PaymentMessagingConfig.EXCHANGE), eq(PaymentMessagingConfig.ROUTING_KEY),
                any(AMQP.BasicProperties.class), eq(second.getBody()));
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

    private AMQP.BasicProperties redriveOnce(Map<String, Object> headers) throws Exception {
        when(channel.messageCount(DLQ)).thenReturn(1L);
        when(channel.basicGet(DLQ, false)).thenReturn(message(1, headers));

        redriver.redrive(channel);

        ArgumentCaptor<AMQP.BasicProperties> props = ArgumentCaptor.forClass(AMQP.BasicProperties.class);
        verify(channel).basicPublish(anyString(), anyString(), props.capture(), any(byte[].class));
        return props.getValue();
    }

    @Test
    void 처음_다시_보내는_메시지에_재투입_횟수_1을_붙이고_다른_속성은_그대로_둔다() throws Exception {
        AMQP.BasicProperties sent = redriveOnce(Map.of("x-death", List.of(), "trace", "t1"));

        assertThat(sent.getHeaders()).containsEntry(PaymentResultDeadLetterRedriver.REDRIVE_COUNT_HEADER, 1L)
                .containsEntry("trace", "t1").containsKey("x-death");
        assertThat(sent.getMessageId()).isEqualTo("m1");
    }

    @Test
    void 헤더가_없던_메시지에도_재투입_횟수를_붙인다() throws Exception {
        AMQP.BasicProperties sent = redriveOnce(null);

        assertThat(sent.getHeaders()).containsEntry(PaymentResultDeadLetterRedriver.REDRIVE_COUNT_HEADER, 1L);
    }

    @Test
    void 다시_보낼_때마다_재투입_횟수를_올린다() throws Exception {
        Map<String, Object> headers = new HashMap<>();
        headers.put(PaymentResultDeadLetterRedriver.REDRIVE_COUNT_HEADER, 4L);

        AMQP.BasicProperties sent = redriveOnce(headers);

        assertThat(sent.getHeaders()).containsEntry(PaymentResultDeadLetterRedriver.REDRIVE_COUNT_HEADER, 5L);
    }

    @Test
    void 재투입_횟수는_숫자나_문자열_헤더에서_읽고_없거나_잘못되면_0이다() {
        String header = PaymentResultDeadLetterRedriver.REDRIVE_COUNT_HEADER;

        assertThat(PaymentResultDeadLetterRedriver.redriveCount(Map.of(header, 3))).isEqualTo(3);
        assertThat(PaymentResultDeadLetterRedriver.redriveCount(Map.of(header, "7"))).isEqualTo(7);
        assertThat(PaymentResultDeadLetterRedriver.redriveCount(Map.of(header, "x"))).isZero();
        assertThat(PaymentResultDeadLetterRedriver.redriveCount(Map.of())).isZero();
        assertThat(PaymentResultDeadLetterRedriver.redriveCount(null)).isZero();
    }

    @Test
    void x_death가_늘지_않아도_자체_재투입_횟수로_경보한다(CapturedOutput output) throws Exception {
        Map<String, Object> headers = new HashMap<>();
        headers.put(PaymentResultDeadLetterRedriver.REDRIVE_COUNT_HEADER, PaymentResultDeadLetterRedriver.ALERT_DEATH_COUNT - 1);
        headers.put("x-death", List.of(Map.of("queue", PaymentMessagingConfig.RESULT_QUEUE, "count", 1L)));

        redriveOnce(headers);

        assertThat(output).contains("결제 결과 확정이 " + PaymentResultDeadLetterRedriver.ALERT_DEATH_COUNT + "번 연속 실패함");
    }

    @Test
    void 자체_헤더가_없는_예전_메시지는_x_death로_경보한다(CapturedOutput output) throws Exception {
        redriveOnce(Map.of("x-death", List.of(Map.of("queue", PaymentMessagingConfig.RESULT_QUEUE, "count", 6L))));

        assertThat(output).contains("결제 결과 확정이 6번 연속 실패함");
    }

    @Test
    void 횟수가_적으면_경보하지_않는다(CapturedOutput output) throws Exception {
        redriveOnce(Map.of(PaymentResultDeadLetterRedriver.REDRIVE_COUNT_HEADER, 1L));

        assertThat(output).doesNotContain("연속 실패함");
    }
}
