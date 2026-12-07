package com.popcon.payment.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.payment.config.PaymentConfig;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.GetResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-07] 재시도를 다 쓴 결제 요청(요청 DLQ)은 메인 앱에 REJECTED로 알리고 지운다. 발행과 ACK는 함께 커밋한다 */
class PaymentRequestDeadLetterHandlerTest {
    private static final String DLQ = PaymentConfig.REQUEST_DEAD_LETTER_QUEUE;

    private final ObjectMapper json = new ObjectMapper();
    private Channel channel;
    private PaymentRequestDeadLetterHandler handler;

    @BeforeEach
    void setUp() {
        channel = mock(Channel.class);
        PaymentRejectionPublisher rejections = new PaymentRejectionPublisher(mock(RabbitTemplate.class), json);
        handler = new PaymentRequestDeadLetterHandler(mock(ConnectionFactory.class), rejections, json);
    }

    private static GetResponse message(long tag, String body) {
        AMQP.BasicProperties props = new AMQP.BasicProperties.Builder().messageId("payment-request-outbox-" + tag).build();
        return new GetResponse(new Envelope(tag, false, PaymentConfig.DEAD_LETTER_EXCHANGE, PaymentConfig.REQUEST_ROUTING_KEY),
                props, body.getBytes(StandardCharsets.UTF_8), 0);
    }

    private static GetResponse request(long tag) {
        return message(tag, "{\"orderType\":\"RESERVATION\",\"orderId\":" + tag + ",\"memberId\":3,"
                + "\"paymentKey\":null,\"orderKey\":\"popcon-R" + tag + "\",\"amount\":30000,\"requestId\":\"req-" + tag + "\"}");
    }

    @Test
    void DLQ의_요청을_거절_결과로_보내고_발행과_ACK를_함께_커밋한다() throws Exception {
        when(channel.messageCount(DLQ)).thenReturn(1L);
        when(channel.basicGet(DLQ, false)).thenReturn(request(12));

        assertThat(handler.handle(channel)).isEqualTo(1);

        ArgumentCaptor<byte[]> body = ArgumentCaptor.forClass(byte[].class);
        InOrder order = inOrder(channel);
        order.verify(channel).txSelect();
        order.verify(channel).basicPublish(eq(PaymentConfig.EXCHANGE), eq(PaymentConfig.ROUTING_KEY),
                any(AMQP.BasicProperties.class), body.capture());
        order.verify(channel).basicAck(12L, false);
        order.verify(channel).txCommit();

        JsonNode sent = json.readTree(body.getValue());
        assertThat(sent.get("result").asText()).isEqualTo("REJECTED");
        assertThat(sent.get("orderId").asLong()).isEqualTo(12);
        assertThat(sent.get("requestId").asText()).isEqualTo("req-12");
        assertThat(sent.get("reason").asText()).isEqualTo(PaymentRequestDeadLetterHandler.REASON);
    }

    @Test
    void 결과_큐_발행이_실패하면_ACK하지_않아_DLQ에_남는다() throws Exception {
        when(channel.messageCount(DLQ)).thenReturn(1L);
        when(channel.basicGet(DLQ, false)).thenReturn(request(12));
        doThrow(new IOException("broker down")).when(channel)
                .basicPublish(anyString(), anyString(), any(AMQP.BasicProperties.class), any(byte[].class));

        assertThatThrownBy(() -> handler.handle(channel)).isInstanceOf(IOException.class);
        verify(channel, never()).basicAck(12L, false);
        verify(channel, never()).txCommit();
    }

    @Test
    void 읽을_수_없는_요청은_알리지_않고_지운다() throws Exception {
        when(channel.messageCount(DLQ)).thenReturn(1L);
        when(channel.basicGet(DLQ, false)).thenReturn(message(7, "not json"));

        assertThat(handler.handle(channel)).isZero();
        verify(channel, never()).basicPublish(anyString(), anyString(), any(AMQP.BasicProperties.class), any(byte[].class));
        verify(channel).basicAck(7L, false);
        verify(channel).txCommit();
    }

    @Test
    void 시작할_때_DLQ에_있던_수만큼만_처리한다() throws Exception {
        when(channel.messageCount(DLQ)).thenReturn(1L);
        when(channel.basicGet(DLQ, false)).thenReturn(request(1), request(2));

        assertThat(handler.handle(channel)).isEqualTo(1);
        verify(channel, times(1)).basicGet(DLQ, false);
    }

    @Test
    void DLQ가_비어_있으면_트랜잭션을_열지_않는다() throws Exception {
        when(channel.messageCount(DLQ)).thenReturn(0L);

        assertThat(handler.handle(channel)).isZero();
        verify(channel, never()).txSelect();
    }
}
