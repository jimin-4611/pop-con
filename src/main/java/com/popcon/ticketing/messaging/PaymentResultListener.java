package com.popcon.ticketing.messaging;

import com.popcon.orderpayment.service.OrderPaymentService;
import com.popcon.ticketing.config.PaymentMessagingConfig;
import com.popcon.ticketing.dto.BookingDtos.PaymentResultMessage;
import com.popcon.ticketing.service.PaymentRequestService;
import com.popcon.ticketing.service.ReservationStateService;
import com.popcon.ticketing.service.TicketTransferService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * [T-08] 결제 승인 결과 구독. Spring A·B·C가 같은 큐를 보고, 메시지 한 건은 그중 한 대만 받는다.
 * 서비스 트랜잭션이 커밋되고 이 메서드가 정상 종료된 뒤에 ACK된다 (acknowledge-mode: auto).
 * 커밋 직후 ACK 전에 꺼지면 같은 메시지가 다시 오지만, 서비스가 예매 상태를 보고 한 번만 확정한다.
 */
@Component
@Profile("cluster")
public class PaymentResultListener {
    private final ReservationStateService stateService;
    private final TicketTransferService transferService;
    private final OrderPaymentService orderPayments;
    private final PaymentRequestService paymentRequests;

    public PaymentResultListener(ReservationStateService stateService, TicketTransferService transferService,
                                 OrderPaymentService orderPayments, PaymentRequestService paymentRequests) {
        this.stateService = stateService;
        this.transferService = transferService;
        this.orderPayments = orderPayments;
        this.paymentRequests = paymentRequests;
    }

    /**
     * [T-08] 예매 결제는 예매 확정, [T-21] 양도 결제는 양도 성사, [F][B-04][P] 후원·숙소 예약·입장권은 각 도메인이 확정.
     * [T-07] REJECTED는 결제가 시작되지 않은 요청이라 어느 도메인에도 실패로 넘기지 않는다 (넘기면 예매가 취소된다)
     */
    @RabbitListener(queues = PaymentMessagingConfig.RESULT_QUEUE, concurrency = "2-4")
    public void onPaymentResult(PaymentResultMessage message) {
        if (message.isRejected()) {
            paymentRequests.applyRejection(message);
        } else if (message.isTransfer()) {
            transferService.applyPaymentResult(message);
        } else if (orderPayments.handles(message)) {
            orderPayments.applyPaymentResult(message);
        } else {
            stateService.applyPaymentResult(message);
        }
    }
}
