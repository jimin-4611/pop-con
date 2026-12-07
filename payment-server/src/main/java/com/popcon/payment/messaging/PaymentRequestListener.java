package com.popcon.payment.messaging;

import com.popcon.payment.config.PaymentConfig;
import com.popcon.payment.service.OrderType;
import com.popcon.payment.service.PaymentException;
import com.popcon.payment.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * [T-07] 메인 앱 아웃박스에서 발행된 결제 요청(popcon.payment.request)을 소비해 PG 승인을 실행한다.
 * Payment 서버가 일시 중단돼도 요청은 RabbitMQ 영속 큐에 남아 재기동 직후 자동으로 처리된다.
 * 결제를 시작하지 못한 요청은 메인 앱에 REJECTED 결과로 알린다 (4xx는 여기서, 재시도를 다 쓴 요청은 요청 DLQ에서).
 */
@Component
@Profile("payment")
public class PaymentRequestListener {
    private static final Logger log = LoggerFactory.getLogger(PaymentRequestListener.class);

    /** requestId: 메인 앱이 요청마다 붙이는 값. 거절 알림에 그대로 돌려준다 (예전 요청에는 없다) */
    public record PaymentRequestMessage(String orderType, long orderId, long memberId,
                                        String paymentKey, String orderKey, Integer amount, String requestId) {}

    private final PaymentService paymentService;
    private final PaymentRejectionPublisher rejections;

    public PaymentRequestListener(PaymentService paymentService, PaymentRejectionPublisher rejections) {
        this.paymentService = paymentService;
        this.rejections = rejections;
    }

    @RabbitListener(queues = PaymentConfig.REQUEST_QUEUE)
    public void onPaymentRequest(PaymentRequestMessage message) {
        try {
            OrderType type = OrderType.parse(message.orderType());
            String status = paymentService.pay(type, message.orderId(), message.memberId(),
                    message.paymentKey(), message.orderKey(), message.amount());
            log.debug("[T-07] 비동기 결제 요청 처리 완료 orderType={} orderId={} status={}",
                    type, message.orderId(), status);
        } catch (PaymentException e) {
            if (e.getStatus().is4xxClientError()) {
                // 만료된 선점·금액 불일치·잘못된 요청은 재시도해도 결과가 같다 → 메인 앱에 알리고 ACK한다
                log.warn("[T-07] 비동기 결제 요청 거부(재시도 안 함) orderId={} status={} msg={}",
                        message.orderId(), e.getStatus().value(), e.getMessage());
                rejections.publish(message, e.getMessage());
                return;
            }
            throw e;
        }
    }
}
