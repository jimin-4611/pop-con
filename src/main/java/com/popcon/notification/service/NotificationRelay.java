package com.popcon.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * [N-05] 서버가 여러 대(cluster)일 때 알림 배지 갱신을 모든 서버에 전한다 (Redis pub/sub).
 * SSE 연결은 각 서버 메모리에만 있어서, 알림을 만든 서버와 회원이 붙은 서버가 다르면 배지가 바로 바뀌지 않았다.
 * 메시지에는 회원 ID만 담고, 받은 서버가 자기 연결이 있을 때만 안 읽은 수를 DB에서 다시 센다 (기준은 DB).
 * 보낸 서버도 같은 채널을 구독하므로 자기 연결에는 구독으로 한 번만 보낸다.
 */
@Component
@Profile("cluster")
public class NotificationRelay {
    static final String CHANNEL = "popcon:notification:unread";
    private static final Logger log = LoggerFactory.getLogger(NotificationRelay.class);

    private final StringRedisTemplate redis;

    public NotificationRelay(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** @return 보냈으면 true. Redis에 못 보내면 false (부른 쪽이 이 서버 연결에만 직접 보낸다) */
    public boolean broadcast(long memberId) {
        try {
            redis.convertAndSend(CHANNEL, Long.toString(memberId));
            return true;
        } catch (RuntimeException e) {
            log.warn("[N-05] 알림 배지 갱신을 다른 서버에 전하지 못함 memberId={}: {}", memberId, e.getMessage());
            return false;
        }
    }

    /** 다른 서버(또는 이 서버)가 보낸 배지 갱신. 이 서버의 SSE 연결로 보낸다 */
    public record UnreadChanged(long memberId) {}

    @Configuration
    @Profile("cluster")
    static class Subscription {
        @Bean
        RedisMessageListenerContainer notificationRelayContainer(RedisConnectionFactory connections,
                                                                 ApplicationEventPublisher events) {
            var container = new RedisMessageListenerContainer();
            container.setConnectionFactory(connections);
            container.addMessageListener((message, pattern) -> {
                try {
                    long memberId = Long.parseLong(new String(message.getBody(), StandardCharsets.UTF_8));
                    events.publishEvent(new UnreadChanged(memberId));
                } catch (NumberFormatException e) {
                    log.warn("[N-05] 알 수 없는 배지 갱신 메시지 무시");
                }
            }, new ChannelTopic(CHANNEL));
            return container;
        }
    }
}
