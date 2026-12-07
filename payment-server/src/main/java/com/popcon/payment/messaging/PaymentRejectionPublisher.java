package com.popcon.payment.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.payment.config.PaymentConfig;
import com.popcon.payment.messaging.PaymentRequestListener.PaymentRequestMessage;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * [T-07] 결제 요청 거절 알림. 결제를 시작하지 못한 요청(4xx 거절, 재시도를 다 쓴 요청)을
 * 결과 큐에 result=REJECTED로 보낸다. 결제 기록을 만들지 않았으므로 예매를 취소하지 않고,
 * 메인 앱은 화면에 사유를 보여 주고 같은 예매로 다시 결제하게 한다 (FAILED와 다르다).
 * requestId는 메인 앱이 요청마다 붙인 값을 그대로 돌려준다 → 다시 보낸 요청에 이전 거절이 붙지 않는다.
 */
@Component
@Profile("payment")
public class PaymentRejectionPublisher {
    public static final String RESULT = "REJECTED";
    private static final long CONFIRM_TIMEOUT_MILLIS = 5_000;
    private static final int REASON_MAX_LENGTH = 200;

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    public PaymentRejectionPublisher(RabbitTemplate rabbitTemplate, ObjectMapper objectMapper) {
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
    }

    /** 브로커 확인까지 기다린다. 실패하면 예외 → 요청 메시지가 ACK되지 않고 재시도·DLQ로 간다 */
    public void publish(PaymentRequestMessage request, String reason) {
        Message message = MessageBuilder.withBody(body(request, reason))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(messageId(request))
                .build();
        rabbitTemplate.invoke(ops -> {
            ops.send(PaymentConfig.EXCHANGE, PaymentConfig.ROUTING_KEY, message);
            ops.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MILLIS);
            return null;
        });
    }

    /** 결제 결과 메시지(PaymentWriter.complete)와 같은 모양에 사유·요청 ID를 더한다 */
    byte[] body(PaymentRequestMessage request, String reason) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", request.orderType() == null || request.orderType().isBlank() ? "RESERVATION" : request.orderType());
        message.put("orderId", request.orderId());
        message.put("memberId", request.memberId());
        message.put("result", RESULT);
        message.put("amount", request.amount() == null ? 0 : request.amount());
        message.put("pgTid", null);
        message.put("reason", reason == null ? null : reason.substring(0, Math.min(reason.length(), REASON_MAX_LENGTH)));
        message.put("requestId", request.requestId());
        try {
            return objectMapper.writeValueAsBytes(message);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static String messageId(PaymentRequestMessage request) {
        return "payment-reject-" + request.orderId() + "-" + request.requestId();
    }
}
