package com.popcon.ticketing.messaging;

import com.popcon.ticketing.config.PaymentMessagingConfig;
import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper;
import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper.RequestOutboxRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * [T-07] 결제 요청 아웃박스 발행기 (Spring → RabbitMQ → Payment 서버).
 *
 * <p>RabbitMQ가 잠시 죽어 있어도 결제 요청이 MySQL payment_outbox(PAYMENT_REQUEST)에 남아 있어 유실되지 않으며,
 * RabbitMQ 복구 시 자동으로 발행된다. Payment 서버가 죽어 있어도 메시지는 RabbitMQ 영속 큐에 안전하게 보관된다.
 */
@Service
@Profile("cluster")
public class PaymentRequestOutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(PaymentRequestOutboxPublisher.class);
    private static final int BATCH_SIZE = 100;
    private static final long CONFIRM_TIMEOUT_MILLIS = 5_000;

    private final PaymentRequestOutboxMapper outboxMapper;
    private final RabbitTemplate rabbitTemplate;

    public PaymentRequestOutboxPublisher(PaymentRequestOutboxMapper outboxMapper, RabbitTemplate rabbitTemplate) {
        this.outboxMapper = outboxMapper;
        this.rabbitTemplate = rabbitTemplate;
    }

    @Scheduled(fixedDelay = 300, initialDelay = 2_000)
    @Transactional
    public void publishPendingRequests() {
        List<RequestOutboxRow> rows = outboxMapper.lockPendingRequests(BATCH_SIZE);
        if (rows.isEmpty()) return;
        List<Long> ids = rows.stream().map(RequestOutboxRow::outboxId).toList();
        try {
            rabbitTemplate.invoke(ops -> {
                for (RequestOutboxRow row : rows) {
                    ops.send(PaymentMessagingConfig.EXCHANGE, PaymentMessagingConfig.REQUEST_ROUTING_KEY,
                            MessageBuilder.withBody(row.payload().getBytes(StandardCharsets.UTF_8))
                                    .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                                    .setContentEncoding(StandardCharsets.UTF_8.name())
                                    .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                                    .setMessageId("payment-request-outbox-" + row.outboxId())
                                    .build());
                }
                ops.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MILLIS);
                return null;
            });
            outboxMapper.markPublished(ids);
            log.info("[T-07] 결제 요청 아웃박스 발행 완료 {}건 (orderId {} ~ {})",
                    ids.size(), rows.getFirst().orderId(), rows.getLast().orderId());
        } catch (RuntimeException e) {
            outboxMapper.markFailed(ids, e.getClass().getSimpleName() + ": " + e.getMessage());
            log.warn("[T-07] 결제 요청 아웃박스 발행 실패, 다음 주기 재시도 {}건 : {}", ids.size(), e.getMessage());
        }
    }
}
