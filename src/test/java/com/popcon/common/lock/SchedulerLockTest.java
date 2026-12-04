package com.popcon.common.lock;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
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
    void runsDirectlyWhenRedisIsAbsent() {
        SchedulerLock lock = SchedulerLock.noop();
        AtomicInteger runs = new AtomicInteger();

        assertThat(lock.tryRun("hold-expiry", Duration.ofSeconds(4), runs::incrementAndGet)).isTrue();
        assertThat(runs.get()).isEqualTo(1);
    }
}
