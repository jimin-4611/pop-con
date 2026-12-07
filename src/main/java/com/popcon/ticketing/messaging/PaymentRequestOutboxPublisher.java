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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * [T-07] 결제 요청 아웃박스 발행기 (Spring → RabbitMQ → Payment 서버).
 *
 * <p>RabbitMQ가 잠시 죽어 있어도 결제 요청이 MySQL payment_outbox(PAYMENT_REQUEST)에 남아 있어 유실되지 않으며,
 * RabbitMQ 복구 시 자동으로 발행된다. Payment 서버가 죽어 있어도 메시지는 RabbitMQ 영속 큐에 안전하게 보관된다.
 * <ul>
 *   <li>발행이 실패하면 다음 시도까지 RETRY_BASE에서 두 배씩 RETRY_MAX까지 기다리고, 실패 중에는 PROBE_BATCH_SIZE건만 시험 발행한다
 *       → RabbitMQ 장애 중에 300ms마다 100건을 잠그고 확인을 5초씩 기다리지 않는다. 한 번 성공하면 바로 원래대로 돌아간다.</li>
 *   <li>MAX_ATTEMPTS번 실패한 요청은 더 보내지 않는다 (PENDING 그대로, 오류 로그). 거절 뒤 다시 요청하면 시도 횟수가 0으로 돌아간다.</li>
 *   <li>잠금·발행은 READ COMMITTED 트랜잭션으로 한다: 결제 서버도 같은 테이블을 SKIP LOCKED로 잠그므로,
 *       REPEATABLE READ의 간격 잠금으로 상대 서비스의 행 삽입을 막지 않게 한다.</li>
 * </ul>
 * 브로커 확인을 기다리는 동안 행 잠금을 쥔다 (최대 CONFIRM_TIMEOUT_MILLIS). 같은 주문의 다시 요청(INSERT IGNORE·되돌리기)은
 * 그동안 기다릴 수 있다. 상태 조회는 잠그지 않는 읽기라 막히지 않는다.
 * TODO(확인 필요): 확인 대기를 트랜잭션 밖으로 빼려면 발행 중 상태(payment_outbox.status 값 추가)가 필요하다. 스키마 담당자 결정 필요.
 */
@Service
@Profile("cluster")
public class PaymentRequestOutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(PaymentRequestOutboxPublisher.class);
    static final int BATCH_SIZE = 100;
    static final int PROBE_BATCH_SIZE = 10;
    private static final long CONFIRM_TIMEOUT_MILLIS = 5_000;
    /** TODO(확인 필요): 기능설계서 9장에 없는 값. 발행 실패 뒤 다음 시도까지 기다리는 시간 (두 배씩, 최대 RETRY_MAX) */
    static final Duration RETRY_BASE = Duration.ofSeconds(1);
    static final Duration RETRY_MAX = Duration.ofSeconds(30);
    /**
     * TODO(확인 필요): 기능설계서 9장에 없는 값. 백오프로 약 7분 30초 → 결제 제한 시간(Policy.PAYMENT_LIMIT_MINUTES)이 이미 끝나
     * 이보다 늦게 보내도 결제를 시작할 수 없다
     */
    static final int MAX_ATTEMPTS = 20;

    private final PaymentRequestOutboxMapper outboxMapper;
    private final RabbitTemplate rabbitTemplate;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private int consecutiveFailures;
    private Instant nextAttemptAt = Instant.MIN;

    @Autowired
    public PaymentRequestOutboxPublisher(PaymentRequestOutboxMapper outboxMapper, RabbitTemplate rabbitTemplate,
                                         PlatformTransactionManager transactionManager) {
        this(outboxMapper, rabbitTemplate, transactionManager, Clock.systemUTC());
    }

    PaymentRequestOutboxPublisher(PaymentRequestOutboxMapper outboxMapper, RabbitTemplate rabbitTemplate,
                                  PlatformTransactionManager transactionManager, Clock clock) {
        this.outboxMapper = outboxMapper;
        this.rabbitTemplate = rabbitTemplate;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 300, initialDelay = 2_000)
    public void publishPendingRequests() {
        if (clock.instant().isBefore(nextAttemptAt)) return;
        int limit = consecutiveFailures == 0 ? BATCH_SIZE : PROBE_BATCH_SIZE;
        Boolean published = transactions.execute(status -> publishBatch(limit));
        if (published == null) return;
        if (published) {
            consecutiveFailures = 0;
            nextAttemptAt = Instant.MIN;
        } else {
            consecutiveFailures++;
            nextAttemptAt = clock.instant().plus(backoff(consecutiveFailures));
        }
    }

    /** n번 연속 실패한 뒤 기다릴 시간 */
    static Duration backoff(int failures) {
        int doublings = Math.min(failures - 1, 30);
        Duration delay = RETRY_BASE.multipliedBy(1L << doublings);
        return delay.compareTo(RETRY_MAX) > 0 ? RETRY_MAX : delay;
    }

    /** @return 발행했으면 true, 실패했으면 false, 보낼 것이 없으면 null */
    private Boolean publishBatch(int limit) {
        List<RequestOutboxRow> rows = outboxMapper.lockPendingRequests(limit, MAX_ATTEMPTS);
        if (rows.isEmpty()) return null;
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
            return true;
        } catch (RuntimeException e) {
            outboxMapper.markFailed(ids, e.getClass().getSimpleName() + ": " + e.getMessage());
            List<Long> exhausted = rows.stream()
                    .filter(row -> row.attemptCount() + 1 >= MAX_ATTEMPTS)
                    .map(RequestOutboxRow::orderId)
                    .toList();
            if (!exhausted.isEmpty()) {
                log.error("[T-07] 결제 요청 발행이 {}번 실패해 더 보내지 않음, 관리자 확인 필요 orderIds={} : {}",
                        MAX_ATTEMPTS, exhausted, e.getMessage());
            }
            log.warn("[T-07] 결제 요청 아웃박스 발행 실패, {} 뒤 재시도 {}건 : {}",
                    backoff(consecutiveFailures + 1), ids.size(), e.getMessage());
            return false;
        }
    }
}
