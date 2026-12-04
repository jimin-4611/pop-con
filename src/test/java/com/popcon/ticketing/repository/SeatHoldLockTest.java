package com.popcon.ticketing.repository;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SeatHoldLockTest {

    @Test
    @SuppressWarnings("unchecked")
    void returnsTokenWhenAcquiredAndNullWhenContended() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), eq(List.of("popcon:lock:seat:10:1", "popcon:lock:seat:10:2")),
                any(), any()))
                .thenReturn(0L, 1L);

        SeatHoldLock lock = new SeatHoldLock(redis);

        String token = lock.tryAcquire(10L, List.of(1L, 2L));
        assertThat(token).isNotNull().isNotEqualTo(SeatHoldLock.BYPASS_TOKEN);
        assertThat(lock.tryAcquire(10L, List.of(1L, 2L))).isNull();

        lock.release(10L, List.of(1L, 2L), token);
        verify(redis).execute(any(RedisScript.class), eq(List.of("popcon:lock:seat:10:1", "popcon:lock:seat:10:2")),
                eq(token));
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallsBackToBypassWhenRedisFails() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(), any()))
                .thenThrow(new QueryTimeoutException("timeout"));

        SeatHoldLock lock = new SeatHoldLock(redis);
        assertThat(lock.tryAcquire(10L, List.of(1L))).isEqualTo(SeatHoldLock.BYPASS_TOKEN);
    }
}
