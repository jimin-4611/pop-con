package com.popcon.ticketing.messaging;

import com.popcon.ticketing.config.PaymentMessagingConfig;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * [T-08] 결제 결과 DLQ 재투입. 확정 처리가 재시도(3번)까지 실패한 결제 결과는 DLQ로 간다.
 * DLQ를 아무도 읽지 않으면 돈은 승인됐는데 예매는 PENDING, 좌석은 HOLD로 남는다 (만료 스케줄러는 결제 승인된 예매를 건너뛴다).
 * - 주기마다 DLQ의 메시지를 결과 큐로 다시 보낸다. 확정 처리는 예매 상태를 보고 한 번만 확정하므로 다시 받아도 안전하다.
 * - 결과 큐 발행과 DLQ ACK를 AMQP 트랜잭션 하나로 커밋한다 (중간에 꺼지면 DLQ에 남는다).
 * - 한 번 실행에서는 시작할 때 DLQ에 있던 수만큼만 옮긴다 (곧바로 다시 실패해 돌아온 메시지를 같은 실행에서 또 옮기지 않게).
 * - 계속 실패하는 메시지도 지우지 않고 계속 다시 보낸다. 일정 횟수를 넘으면 오류 로그로 관리자 확인을 요청한다.
 *   횟수는 다시 보낼 때마다 올리는 자체 헤더(REDRIVE_COUNT_HEADER)로 센다. 브로커의 x-death는 클라이언트가 다시 발행한
 *   메시지에서 누적되지 않을 수 있어(RabbitMQ 버전별 차이) 보조로만 본다.
 * Spring을 여러 대 띄워도 메시지 한 건은 한 대만 가져간다.
 */
@Component
@Profile("cluster")
public class PaymentResultDeadLetterRedriver {
    private static final Logger log = LoggerFactory.getLogger(PaymentResultDeadLetterRedriver.class);
    /** TODO(확인 필요): 기능설계서 9장에 없는 값. 장애가 길어도 메시지를 잃지 않게 지우지 않고 이 간격으로 계속 다시 보낸다 */
    static final long REDRIVE_INTERVAL_MILLIS = 60_000L;
    static final int BATCH_SIZE = 100;
    /** 결과 큐에서 이만큼 DLQ로 넘어온 메시지는 오류 로그를 남긴다 */
    static final long ALERT_DEATH_COUNT = 5;
    /** 이 재투입기가 DLQ에서 결과 큐로 다시 보낸 횟수 */
    static final String REDRIVE_COUNT_HEADER = "x-popcon-redrive-count";

    private final ConnectionFactory connectionFactory;

    public PaymentResultDeadLetterRedriver(ConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    @Scheduled(fixedDelay = REDRIVE_INTERVAL_MILLIS, initialDelay = 30_000L)
    public void redrive() {
        // 발행 확인(publisher confirms)을 켠 연결 팩토리의 채널은 확인 모드로 만들어져 txSelect와 함께 쓸 수 없다.
        // 캐시를 거치지 않는 원래 연결에서 채널을 따로 열어 트랜잭션 전용으로 쓰고 닫는다
        try (Connection connection = connectionFactory.createConnection();
             Channel channel = connection.getDelegate().createChannel()) {
            int moved = redrive(channel);
            if (moved > 0) log.warn("[T-08] 결제 결과 DLQ에서 {}건을 결과 큐로 다시 보냄", moved);
        } catch (Exception e) {
            log.warn("[T-08] 결제 결과 DLQ 재투입 실패, 다음 주기에 다시 시도: {}", e.getMessage());
        }
    }

    /** @return 결과 큐로 옮긴 메시지 수 */
    int redrive(Channel channel) throws Exception {
        long waiting = channel.messageCount(PaymentMessagingConfig.DEAD_LETTER_QUEUE);
        if (waiting == 0) return 0;
        channel.txSelect();
        int moved = 0;
        for (long i = 0; i < Math.min(waiting, BATCH_SIZE); i++) {
            GetResponse message = channel.basicGet(PaymentMessagingConfig.DEAD_LETTER_QUEUE, false);
            if (message == null) break;
            Map<String, Object> headers = message.getProps().getHeaders();
            long redrives = redriveCount(headers);
            // DLQ에 있는 메시지는 처음 한 번 + 다시 보낸 횟수만큼 결과 큐에서 실패했다
            long deaths = Math.max(redrives + 1, deathCount(headers));
            if (deaths >= ALERT_DEATH_COUNT) {
                log.error("[T-08] 결제 결과 확정이 {}번 연속 실패함, 관리자 확인 필요 messageId={}",
                        deaths, message.getProps().getMessageId());
            }
            channel.basicPublish(PaymentMessagingConfig.EXCHANGE, PaymentMessagingConfig.ROUTING_KEY,
                    withRedriveCount(message.getProps(), redrives + 1), message.getBody());
            channel.basicAck(message.getEnvelope().getDeliveryTag(), false);
            channel.txCommit();
            moved++;
        }
        return moved;
    }

    static long redriveCount(Map<String, Object> headers) {
        if (headers == null) return 0;
        Object value = headers.get(REDRIVE_COUNT_HEADER);
        if (value instanceof Number number) return number.longValue();
        if (value == null) return 0;
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static AMQP.BasicProperties withRedriveCount(AMQP.BasicProperties props, long count) {
        Map<String, Object> headers = props.getHeaders() == null ? new HashMap<>() : new HashMap<>(props.getHeaders());
        headers.put(REDRIVE_COUNT_HEADER, count);
        return props.builder().headers(headers).build();
    }

    /** RabbitMQ가 붙이는 x-death 헤더에서 결과 큐에서 죽은 횟수 */
    static long deathCount(Map<String, Object> headers) {
        if (headers == null || !(headers.get("x-death") instanceof List<?> deaths)) return 0;
        for (Object death : deaths) {
            if (death instanceof Map<?, ?> entry
                    && PaymentMessagingConfig.RESULT_QUEUE.equals(String.valueOf(entry.get("queue")))
                    && entry.get("count") instanceof Number count) {
                return count.longValue();
            }
        }
        return 0;
    }
}
