package com.popcon.ticketing.messaging;

import com.popcon.orderpayment.service.OrderPaymentService;
import com.popcon.ticketing.dto.BookingDtos.PaymentResultMessage;
import com.popcon.ticketing.service.PaymentRequestService;
import com.popcon.ticketing.service.ReservationStateService;
import com.popcon.ticketing.service.TicketTransferService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-07][T-08] 결제 결과 구독: REJECTED(결제를 시작하지 못한 요청)는 실패 처리(예매 취소)로 넘기지 않는다 */
class PaymentResultListenerTest {
    private ReservationStateService stateService;
    private TicketTransferService transferService;
    private OrderPaymentService orderPayments;
    private PaymentRequestService paymentRequests;
    private PaymentResultListener listener;

    @BeforeEach
    void setUp() {
        stateService = mock(ReservationStateService.class);
        transferService = mock(TicketTransferService.class);
        orderPayments = mock(OrderPaymentService.class);
        paymentRequests = mock(PaymentRequestService.class);
        listener = new PaymentResultListener(stateService, transferService, orderPayments, paymentRequests);
    }

    @Test
    void 거절_결과는_요청_행에만_남기고_예매를_실패로_닫지_않는다() {
        PaymentResultMessage rejected = new PaymentResultMessage("RESERVATION", 101, 3, "REJECTED", 30000, null,
                "좌석 선점 시간이 지났어요.", "req-1");

        listener.onPaymentResult(rejected);

        verify(paymentRequests).applyRejection(rejected);
        verify(stateService, never()).applyPaymentResult(any());
        verify(transferService, never()).applyPaymentResult(any());
        verify(orderPayments, never()).applyPaymentResult(any());
    }

    @Test
    void 결제_실패_결과는_지금처럼_예매에_반영한다() {
        PaymentResultMessage failed = new PaymentResultMessage("RESERVATION", 101, 3, "FAILED", 30000, null);
        when(orderPayments.handles(failed)).thenReturn(false);

        listener.onPaymentResult(failed);

        verify(stateService).applyPaymentResult(failed);
        verify(paymentRequests, never()).applyRejection(any());
    }

    private static PaymentResultMessage read(String json) {
        var props = new MessageProperties();
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        // @RabbitListener 파라미터 타입과 같은 방식으로 읽는다
        props.setInferredArgumentType(PaymentResultMessage.class);
        var message = MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8)).andProperties(props).build();
        return (PaymentResultMessage) new Jackson2JsonMessageConverter().fromMessage(message);
    }

    @Test
    void 결제_서버의_거절_메시지와_예전_결과_메시지를_모두_읽는다() {
        PaymentResultMessage rejected = read("{\"type\":\"RESERVATION\",\"orderId\":101,\"memberId\":3,"
                + "\"result\":\"REJECTED\",\"amount\":30000,\"pgTid\":null,\"reason\":\"사유\",\"requestId\":\"req-1\"}");
        PaymentResultMessage legacy = read("{\"type\":\"RESERVATION\",\"orderId\":101,\"memberId\":3,"
                + "\"result\":\"APPROVED\",\"amount\":30000,\"pgTid\":\"tid\"}");

        assertThat(rejected.isRejected()).isTrue();
        assertThat(rejected.reason()).isEqualTo("사유");
        assertThat(rejected.requestId()).isEqualTo("req-1");
        assertThat(legacy.isRejected()).isFalse();
        assertThat(legacy.pgTid()).isEqualTo("tid");
        assertThat(legacy.reason()).isNull();
    }
}
