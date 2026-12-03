package com.popcon.member.security;

import com.popcon.common.constant.Policy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-02][M-03] IP별 로그인 실패·계정 찾기 요청 제한. Redis 장애 때는 막지 않는다 */
class ClientIpLimiterTest {

    private static final String IP = "203.0.113.7";
    private static final String LOGIN_KEY = "popcon:member:login-fail-ip:" + IP;
    private static final String RECOVERY_KEY = "popcon:member:recovery-ip:" + IP;

    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private ClientIpLimiter limiter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        limiter = new ClientIpLimiter(redis);
    }

    @Test
    void 실패가_한도_미만이면_로그인을_막지_않는다() {
        when(values.get(LOGIN_KEY)).thenReturn(null, Integer.toString(Policy.LOGIN_IP_MAX_FAIL - 1));

        assertThat(limiter.isLoginBlocked(IP)).isFalse();
        assertThat(limiter.isLoginBlocked(IP)).isFalse();
    }

    @Test
    void 실패가_한도에_차면_로그인을_막는다() {
        when(values.get(LOGIN_KEY)).thenReturn(Integer.toString(Policy.LOGIN_IP_MAX_FAIL));

        assertThat(limiter.isLoginBlocked(IP)).isTrue();
    }

    @Test
    void 첫_실패_때만_만료_시간을_건다() {
        when(values.increment(LOGIN_KEY)).thenReturn(1L, 2L);

        limiter.recordLoginFailure(IP);
        limiter.recordLoginFailure(IP);

        verify(redis).expire(LOGIN_KEY, Duration.ofMinutes(Policy.LOGIN_IP_WINDOW_MINUTES));
    }

    @Test
    void 계정_찾기_요청은_한도까지만_받는다() {
        when(values.increment(RECOVERY_KEY)).thenReturn((long) Policy.RECOVERY_IP_MAX_REQUESTS,
                Policy.RECOVERY_IP_MAX_REQUESTS + 1L);

        assertThat(limiter.tryAcquireRecovery(IP)).isTrue();
        assertThat(limiter.tryAcquireRecovery(IP)).isFalse();
    }

    @Test
    void Redis를_쓸_수_없으면_막지_않는다() {
        when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        when(values.increment(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(limiter.isLoginBlocked(IP)).isFalse();
        assertThat(limiter.tryAcquireRecovery(IP)).isTrue();
        limiter.recordLoginFailure(IP);
    }

    @Test
    void IP를_알_수_없으면_세지_않는다() {
        assertThat(limiter.isLoginBlocked(null)).isFalse();
        assertThat(limiter.tryAcquireRecovery(" ")).isTrue();
        limiter.recordLoginFailure(null);

        verify(redis, never()).opsForValue();
        verify(redis, never()).expire(anyString(), any(Duration.class));
    }
}
