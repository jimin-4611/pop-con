package com.popcon.ticketing.repository;

import com.popcon.common.constant.Policy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [T-06] 실제 Redis로 선점 요청 제한(회원당 10초에 5회, 미끄러지는 창)을 확인한다.
 * 테스트 전용 Redis DB(15번)를 비우고 쓴다. 실행: POPCON_DB_INTEGRATION=true SPRING_DATA_REDIS_HOST=... ./gradlew test
 */
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
class BookingGuardRepositoryRedisIntegrationTest {
    private static final long MEMBER = 990_001L;
    private static final long WINDOW = Policy.HOLD_RATE_LIMIT_WINDOW_SECONDS * 1000L;
    private static final long T0 = 1_800_000_000_000L;

    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private BookingGuardRepository guard;

    @BeforeEach
    void setUp() {
        var config = new RedisStandaloneConfiguration(
                System.getenv().getOrDefault("SPRING_DATA_REDIS_HOST", "127.0.0.1"),
                Integer.parseInt(System.getenv().getOrDefault("SPRING_DATA_REDIS_PORT", "6379")));
        config.setDatabase(15);
        factory = new LettuceConnectionFactory(config);
        factory.afterPropertiesSet();
        factory.start();
        redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
        flush();
        guard = new BookingGuardRepository(redis);
    }

    @AfterEach
    void tearDown() {
        flush();
        factory.destroy();
    }

    private void flush() {
        redis.execute((RedisCallback<Object>) c -> { c.serverCommands().flushDb(); return null; });
    }

    @Test
    void 한_창에서_한도까지만_통과한다() {
        for (int i = 0; i < Policy.HOLD_RATE_LIMIT_COUNT; i++) {
            assertThat(guard.tryAcquireHoldRate(MEMBER, T0 + i)).isTrue();
        }
        assertThat(guard.tryAcquireHoldRate(MEMBER, T0 + 100)).isFalse();
        // 다른 회원은 따로 센다
        assertThat(guard.tryAcquireHoldRate(MEMBER + 1, T0 + 100)).isTrue();
    }

    @Test
    void 고정_창의_경계를_걸쳐도_10초_안에는_한도까지만_통과한다() {
        // 예전 고정 창(10초 단위)의 경계 바로 앞에서 5회, 바로 뒤에서 5회 → 예전에는 10회가 모두 통과했다
        long boundary = (T0 / WINDOW + 1) * WINDOW;
        int allowed = 0;
        for (int i = 0; i < Policy.HOLD_RATE_LIMIT_COUNT; i++) {
            if (guard.tryAcquireHoldRate(MEMBER, boundary - 500 + i)) allowed++;
        }
        for (int i = 0; i < Policy.HOLD_RATE_LIMIT_COUNT; i++) {
            if (guard.tryAcquireHoldRate(MEMBER, boundary + 500 + i)) allowed++;
        }
        assertThat(allowed).isEqualTo(Policy.HOLD_RATE_LIMIT_COUNT);
    }

    @Test
    void 창이_지나면_다시_통과한다() {
        for (int i = 0; i < Policy.HOLD_RATE_LIMIT_COUNT; i++) {
            guard.tryAcquireHoldRate(MEMBER, T0 + i * 1000L);
        }
        // 첫 요청(T0)만 창 밖으로 나간 시점: 한 번만 더 통과한다
        assertThat(guard.tryAcquireHoldRate(MEMBER, T0 + WINDOW)).isTrue();
        assertThat(guard.tryAcquireHoldRate(MEMBER, T0 + WINDOW + 1)).isFalse();
        // 거부된 요청은 세지 않는다: 두 번째 요청(T0+1초)이 나가면 또 한 번
        assertThat(guard.tryAcquireHoldRate(MEMBER, T0 + WINDOW + 1000)).isTrue();
    }

    @Test
    void 동시_요청_100건_중_정확히_한도만큼만_통과한다() throws Exception {
        int requests = 100;
        ExecutorService pool = Executors.newFixedThreadPool(20);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(requests);
        AtomicInteger allowed = new AtomicInteger();
        for (int i = 0; i < requests; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    if (guard.tryAcquireHoldRate(MEMBER, T0)) allowed.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(allowed.get()).isEqualTo(Policy.HOLD_RATE_LIMIT_COUNT);
    }
}
