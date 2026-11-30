package com.popcon.notification.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [N-05] 실제 Redis로 서버 두 대를 흉내 낸다: A 서버가 보낸 배지 갱신을 B 서버(와 A 자신)가 받는다.
 * 실행: POPCON_DB_INTEGRATION=true SPRING_DATA_REDIS_HOST=... ./gradlew test
 */
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
class NotificationRelayRedisIntegrationTest {
    private final List<LettuceConnectionFactory> factories = new CopyOnWriteArrayList<>();
    private final List<RedisMessageListenerContainer> containers = new CopyOnWriteArrayList<>();

    @AfterEach
    void tearDown() throws Exception {
        for (var c : containers) c.destroy();
        for (var f : factories) f.destroy();
    }

    private LettuceConnectionFactory connect() {
        var config = new RedisStandaloneConfiguration(
                System.getenv().getOrDefault("SPRING_DATA_REDIS_HOST", "127.0.0.1"),
                Integer.parseInt(System.getenv().getOrDefault("SPRING_DATA_REDIS_PORT", "6379")));
        var factory = new LettuceConnectionFactory(config);
        factory.afterPropertiesSet();
        factory.start();
        factories.add(factory);
        return factory;
    }

    /** 서버 한 대: 구독 컨테이너가 받은 회원 ID를 모은다 */
    private List<Long> server(List<Long> received) throws Exception {
        var container = new NotificationRelay.Subscription()
                .notificationRelayContainer(connect(), event -> {
                    if (event instanceof NotificationRelay.UnreadChanged changed) received.add(changed.memberId());
                });
        container.afterPropertiesSet();
        container.start();
        containers.add(container);
        return received;
    }

    @Test
    void aBadgeUpdateSentByOneServerReachesEveryServer() throws Exception {
        List<Long> serverA = server(new CopyOnWriteArrayList<>());
        List<Long> serverB = server(new CopyOnWriteArrayList<>());
        Thread.sleep(500); // 구독이 붙을 시간
        var relayA = new NotificationRelay(new StringRedisTemplate(connect()));

        assertThat(relayA.broadcast(42L)).isTrue();

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while ((serverA.isEmpty() || serverB.isEmpty()) && System.nanoTime() < deadline) Thread.sleep(50);
        assertThat(serverB).as("다른 서버").containsExactly(42L);
        assertThat(serverA).as("보낸 서버 자신도 구독으로 받는다 (직접 보내지 않으므로 한 번)").containsExactly(42L);
    }
}
