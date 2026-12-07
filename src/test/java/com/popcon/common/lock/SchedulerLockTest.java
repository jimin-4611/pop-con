package com.popcon.common.lock;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SchedulerLockTest {

    @Test
    void runsActionOnlyWhenLockIsAcquired() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(eq("popcon:lock:scheduler:hold-expiry"), anyString(), eq(Duration.ofSeconds(4))))
                .thenReturn(true, false);

        SchedulerLock lock = new SchedulerLock(redis);
        AtomicInteger runs = new AtomicInteger();

        assertThat(lock.tryRun("hold-expiry", Duration.ofSeconds(4), runs::incrementAndGet)).isTrue();
        assertThat(lock.tryRun("hold-expiry", Duration.ofSeconds(4), runs::incrementAndGet)).isFalse();
        assertThat(runs.get()).isEqualTo(1);
    }

    @Test
    void skipsActionWhenRedisFails() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(), anyString(), eq(Duration.ofSeconds(4))))
                .thenThrow(new QueryTimeoutException("timeout"));

        SchedulerLock lock = new SchedulerLock(redis);
        AtomicInteger runs = new AtomicInteger();

        assertThat(lock.tryRun("hold-expiry", Duration.ofSeconds(4), runs::incrementAndGet)).isFalse();
        assertThat(runs.get()).isZero();
    }

    @Test
    void renewingLockExtendsOnlyWhileStillOwnedAndStopsWhenLost() {
        // ES-7: 오래 걸리는 작업은 단계마다 소유자일 때만 TTL을 늘리고, 이미 남의 락이면 false
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(eq("popcon:lock:scheduler:index"), anyString(), eq(Duration.ofSeconds(25))))
                .thenReturn(true);
        when(redis.execute(any(RedisScript.class), eq(List.of("popcon:lock:scheduler:index")), anyString(),
                eq("25000"))).thenReturn(1L, 0L);

        SchedulerLock lock = new SchedulerLock(redis);
        List<Boolean> renewed = new ArrayList<>();

        boolean ran = lock.tryRunRenewing("index", Duration.ofSeconds(25), lease -> {
            renewed.add(lease.renew());
            renewed.add(lease.renew());
        });

        assertThat(ran).isTrue();
        assertThat(renewed).containsExactly(true, false);
    }

    @Test
    void renewingLockSkipsWhenHeldElsewhereAndReportsLostWhenRedisFails() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(), anyString(), eq(Duration.ofSeconds(25)))).thenReturn(false, true);
        when(redis.execute(any(RedisScript.class), any(List.class), anyString(), anyString()))
                .thenThrow(new QueryTimeoutException("timeout"));

        SchedulerLock lock = new SchedulerLock(redis);
        List<Boolean> renewed = new ArrayList<>();

        assertThat(lock.tryRunRenewing("index", Duration.ofSeconds(25), lease -> renewed.add(lease.renew()))).isFalse();
        assertThat(renewed).isEmpty();
        assertThat(lock.tryRunRenewing("index", Duration.ofSeconds(25), lease -> renewed.add(lease.renew()))).isTrue();
        assertThat(renewed).containsExactly(false);
    }

    @Test
    void renewingLockWithoutRedisAlwaysKeepsTheLease() {
        List<Boolean> renewed = new ArrayList<>();

        assertThat(SchedulerLock.noop().tryRunRenewing("index", Duration.ofSeconds(25),
                lease -> renewed.add(lease.renew()))).isTrue();
        assertThat(renewed).containsExactly(true);
    }

    @Test
    void runsDirectlyWhenRedisIsAbsent() {
        SchedulerLock lock = SchedulerLock.noop();
        AtomicInteger runs = new AtomicInteger();

        assertThat(lock.tryRun("hold-expiry", Duration.ofSeconds(4), runs::incrementAndGet)).isTrue();
        assertThat(runs.get()).isEqualTo(1);
    }
}
