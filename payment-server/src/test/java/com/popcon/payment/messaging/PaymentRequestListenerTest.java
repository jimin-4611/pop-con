package com.popcon.payment.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.payment.messaging.PaymentRequestListener.PaymentRequestMessage;
import com.popcon.payment.service.OrderType;
import com.popcon.payment.service.PaymentException;
import com.popcon.payment.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-07] 결제 요청 소비: 4xx 거절은 메인 앱에 REJECTED로 알리고 ACK, 그 밖의 오류는 재시도(→ DLQ) */
class PaymentRequestListenerTest {
    private static final PaymentRequestMessage REQUEST =
            new PaymentRequestMessage("RESERVATION", 12, 3, "tgen_pk1", "popcon-R12-20261127101500", 30000, "req-1");

    private PaymentService paymentService;
    private PaymentRejectionPublisher rejections;
    private PaymentRequestListener listener;

    @BeforeEach
    void setUp() {
        paymentService = mock(PaymentService.class);
        rejections = mock(PaymentRejectionPublisher.class);
        listener = new PaymentRequestListener(paymentService, rejections);
    }

    private void payThrows(HttpStatus status, String message) {
        when(paymentService.pay(OrderType.RESERVATION, 12, 3, "tgen_pk1", "popcon-R12-20261127101500", 30000))
                .thenThrow(new PaymentException(status, message));
    }

    @Test
    void 결제_서버가_4xx로_거절하면_사유와_함께_메인_앱에_알리고_ACK한다() {
        payThrows(HttpStatus.CONFLICT, "좌석 선점 시간이 지났어요. 좌석을 다시 선택해 주세요.");

        listener.onPaymentRequest(REQUEST);

        verify(rejections).publish(REQUEST, "좌석 선점 시간이 지났어요. 좌석을 다시 선택해 주세요.");
    }

    @Test
    void 주문_종류가_잘못된_요청도_거절로_알린다() {
        PaymentRequestMessage bad = new PaymentRequestMessage("NOPE", 12, 3, null, null, null, "req-2");

        listener.onPaymentRequest(bad);

        verify(rejections).publish(bad, "주문 종류가 올바르지 않아요.");
    }

    @Test
    void 클라이언트_오류가_아닌_오류는_알리지_않고_다시_던져_재시도한다() {
        payThrows(HttpStatus.SERVICE_UNAVAILABLE, "DB 연결 실패");

        assertThatThrownBy(() -> listener.onPaymentRequest(REQUEST)).isInstanceOf(PaymentException.class);
        verify(rejections, never()).publish(any(), anyString());
    }

    @Test
    void 거절_알림_발행이_실패하면_예외로_ACK하지_않는다() {
        payThrows(HttpStatus.CONFLICT, "주문 금액이 맞지 않아요.");
        doThrow(new AmqpException("broker down"))
                .when(rejections).publish(any(), anyString());

        assertThatThrownBy(() -> listener.onPaymentRequest(REQUEST))
                .isInstanceOf(AmqpException.class);
    }

    @Test
    void 승인을_시작하면_거절을_알리지_않는다() {
        when(paymentService.pay(any(), any(Long.class), any(Long.class), any(), any(), any())).thenReturn("APPROVED");

        listener.onPaymentRequest(REQUEST);

        verify(rejections, never()).publish(any(), anyString());
    }

    @Test
    void 거절_메시지는_결제_결과와_같은_모양에_REJECTED와_요청_ID를_싣는다() throws Exception {
        ObjectMapper json = new ObjectMapper();
        PaymentRejectionPublisher publisher = new PaymentRejectionPublisher(mock(RabbitTemplate.class), json);

        JsonNode body = json.readTree(publisher.body(REQUEST, "결제 정보가 주문과 맞지 않아요."));

        assertThat(body.get("type").asText()).isEqualTo("RESERVATION");
        assertThat(body.get("orderId").asLong()).isEqualTo(12);
        assertThat(body.get("memberId").asLong()).isEqualTo(3);
        assertThat(body.get("result").asText()).isEqualTo("REJECTED");
        assertThat(body.get("amount").asInt()).isEqualTo(30000);
        assertThat(body.get("pgTid").isNull()).isTrue();
        assertThat(body.get("reason").asText()).isEqualTo("결제 정보가 주문과 맞지 않아요.");
        assertThat(body.get("requestId").asText()).isEqualTo("req-1");
    }

    @Test
    void 주문_종류가_없는_예전_요청은_예매로_알리고_사유는_200자로_자른다() throws Exception {
        ObjectMapper json = new ObjectMapper();
        PaymentRejectionPublisher publisher = new PaymentRejectionPublisher(mock(RabbitTemplate.class), json);
        PaymentRequestMessage legacy = new PaymentRequestMessage(null, 12, 3, null, null, null, null);

        JsonNode body = json.readTree(publisher.body(legacy, "가".repeat(300)));

        assertThat(body.get("type").asText()).isEqualTo("RESERVATION");
        assertThat(body.get("amount").asInt()).isZero();
        assertThat(body.get("reason").asText()).hasSize(200);
        assertThat(body.get("requestId").isNull()).isTrue();
    }
}
