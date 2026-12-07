package com.popcon.payment.service;

import com.popcon.payment.config.PaymentConfig;
import com.popcon.payment.mapper.OutboxMapper;
import com.popcon.payment.mapper.OutboxMapper.OutboxRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * [T-07] 아웃박스 발행. 오래된 발행 대기 건부터 RabbitMQ로 보내고,
 * 브로커가 받았다는 확인(publisher confirm)을 받은 뒤에만 PUBLISHED로 바꾼다.
 * RabbitMQ가 꺼져 있으면 PENDING 그대로 두고 다음 실행에서 다시 보낸다.
 * 확인 직전에 꺼지면 같은 메시지가 두 번 갈 수 있다 → 메인 앱이 orderId로 한 번만 확정한다.
 * 잠금·발행은 READ COMMITTED 트랜잭션으로 한다: 메인 앱도 같은 테이블(PAYMENT_REQUEST)을 SKIP LOCKED로 잠그므로,
 * REPEATABLE READ의 간격 잠금으로 상대 서비스의 행 삽입을 막지 않게 한다.
 * TODO(확인 필요): 인덱스 (status, event_type, outbox_id)가 생기면 두 서비스가 서로의 행을 아예 읽지 않는다. 스키마 담당자 결정 필요.
 */
@Service
@Profile("payment")
public class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int BATCH_SIZE = 100;
    private static final long CONFIRM_TIMEOUT_MILLIS = 5_000;

    private final OutboxMapper outboxMapper;
    private final RabbitTemplate rabbitTemplate;

    public OutboxPublisher(OutboxMapper outboxMapper, RabbitTemplate rabbitTemplate) {
        this.outboxMapper = outboxMapper;
        this.rabbitTemplate = rabbitTemplate;
        rabbitTemplate.setReturnsCallback(returned -> log.error("[T-07] 라우팅 실패로 반송된 메시지 id={} reply={}",
                returned.getMessage().getMessageProperties().getMessageId(), returned.getReplyText()));
    }

    @Scheduled(fixedDelay = 1_000, initialDelay = 3_000)
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void publishPending() {
        List<OutboxRow> rows = outboxMapper.lockPending(BATCH_SIZE);
        if (rows.isEmpty()) return;
        List<Long> ids = rows.stream().map(OutboxRow::outboxId).toList();
        try {
            rabbitTemplate.invoke(ops -> {
                for (OutboxRow row : rows) {
                    ops.send(PaymentConfig.EXCHANGE, PaymentConfig.ROUTING_KEY, MessageBuilder
                            .withBody(row.payload().getBytes(StandardCharsets.UTF_8))
                            .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                            .setContentEncoding(StandardCharsets.UTF_8.name())
                            .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                            .setMessageId("payment-outbox-" + row.outboxId())
                            .build());
                }
                ops.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MILLIS);
                return null;
            });
            outboxMapper.markPublished(ids);
            log.info("[T-07] 아웃박스 발행 완료 {}건 (orderId {} ~ {})", ids.size(),
                    rows.getFirst().orderId(), rows.getLast().orderId());
        } catch (RuntimeException e) {
            outboxMapper.markFailed(ids, e.getClass().getSimpleName() + ": " + e.getMessage());
            log.warn("[T-07] 아웃박스 발행 실패, 다음 실행에서 재시도 {}건 : {}", ids.size(), e.getMessage());
        }
    }
}
