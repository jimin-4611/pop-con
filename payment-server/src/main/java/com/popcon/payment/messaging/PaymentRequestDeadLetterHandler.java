package com.popcon.payment.messaging;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.popcon.payment.config.PaymentConfig;
import com.popcon.payment.messaging.PaymentRequestListener.PaymentRequestMessage;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * [T-07] 결제 요청 DLQ 처리. 4xx가 아닌 오류로 재시도(3번)까지 실패한 결제 요청은 요청 DLQ로 간다.
 * 이 요청들을 메인 앱에 REJECTED 결과로 알려, 화면이 "확정 대기"에 멈추지 않고 선점 시간 안에 다시 결제하게 한다.
 * - 다시 처리(재투입)하지 않는다: 선점이 끝난 뒤 승인될 수 있고, 결제 기록을 만들기 전에 실패한 요청이라 돈은 나가지 않았다.
 *   결제 기록이 이미 생긴 요청이면 재확인 스케줄러가 결과를 정하고, 메인 앱은 결제 기록을 거절보다 먼저 본다.
 * - 결과 큐 발행과 DLQ ACK를 AMQP 트랜잭션 하나로 커밋한다 (중간에 꺼지면 DLQ에 남아 다음 실행에서 다시 보낸다).
 * - 한 번 실행에서는 시작할 때 DLQ에 있던 수만큼만 처리한다.
 * 결제 서버를 여러 대 띄워도 메시지 한 건은 한 대만 가져간다.
 */
@Component
@Profile("payment")
public class PaymentRequestDeadLetterHandler {
    private static final Logger log = LoggerFactory.getLogger(PaymentRequestDeadLetterHandler.class);
    /** TODO(확인 필요): 기능설계서 9장에 없는 값. 재시도를 다 쓴 요청을 회원에게 알리기까지 최대 이만큼 더 걸린다 */
    static final long INTERVAL_MILLIS = 30_000L;
    static final int BATCH_SIZE = 100;
    static final String REASON = "결제 요청을 처리하지 못했어요. 잠시 후 다시 결제해 주세요.";

    private final ConnectionFactory connectionFactory;
    private final PaymentRejectionPublisher rejections;
    private final ObjectReader requestReader;

    public PaymentRequestDeadLetterHandler(ConnectionFactory connectionFactory, PaymentRejectionPublisher rejections,
                                           ObjectMapper objectMapper) {
        this.connectionFactory = connectionFactory;
        this.rejections = rejections;
        this.requestReader = objectMapper.readerFor(PaymentRequestMessage.class)
                .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @Scheduled(fixedDelay = INTERVAL_MILLIS, initialDelay = 30_000L)
    public void handleDeadLetters() {
        // 발행 확인(publisher confirms)을 켠 연결 팩토리의 채널은 확인 모드로 만들어져 txSelect와 함께 쓸 수 없다.
        // 캐시를 거치지 않는 원래 연결에서 채널을 따로 열어 트랜잭션 전용으로 쓰고 닫는다
        try (Connection connection = connectionFactory.createConnection();
             Channel channel = connection.getDelegate().createChannel()) {
            int rejected = handle(channel);
            if (rejected > 0) log.warn("[T-07] 결제 요청 DLQ {}건을 거절 결과로 메인 앱에 알림", rejected);
        } catch (Exception e) {
            log.warn("[T-07] 결제 요청 DLQ 처리 실패, 다음 주기에 다시 시도: {}", e.getMessage());
        }
    }

    /** @return 거절 결과로 보낸 요청 수 */
    int handle(Channel channel) throws IOException {
        long waiting = channel.messageCount(PaymentConfig.REQUEST_DEAD_LETTER_QUEUE);
        if (waiting == 0) return 0;
        channel.txSelect();
        int rejected = 0;
        for (long i = 0; i < Math.min(waiting, BATCH_SIZE); i++) {
            GetResponse message = channel.basicGet(PaymentConfig.REQUEST_DEAD_LETTER_QUEUE, false);
            if (message == null) break;
            PaymentRequestMessage request = parse(message);
            if (request == null) {
                // 주문을 알 수 없어 알릴 곳이 없다. 다시 보내도 같은 결과라 오류 로그만 남기고 지운다
                log.error("[T-07] 읽을 수 없는 결제 요청을 DLQ에서 지움, 관리자 확인 필요 messageId={}",
                        message.getProps().getMessageId());
            } else {
                channel.basicPublish(PaymentConfig.EXCHANGE, PaymentConfig.ROUTING_KEY, properties(request),
                        rejections.body(request, REASON));
                log.warn("[T-07] 재시도를 다 쓴 결제 요청을 거절로 알림 orderId={}", request.orderId());
                rejected++;
            }
            channel.basicAck(message.getEnvelope().getDeliveryTag(), false);
            channel.txCommit();
        }
        return rejected;
    }

    private PaymentRequestMessage parse(GetResponse message) {
        try {
            return requestReader.readValue(message.getBody());
        } catch (IOException e) {
            return null;
        }
    }

    private static AMQP.BasicProperties properties(PaymentRequestMessage request) {
        return new AMQP.BasicProperties.Builder()
                .contentType(MessageProperties.CONTENT_TYPE_JSON)
                .contentEncoding(StandardCharsets.UTF_8.name())
                .deliveryMode(2)
                .messageId(PaymentRejectionPublisher.messageId(request))
                .build();
    }
}
