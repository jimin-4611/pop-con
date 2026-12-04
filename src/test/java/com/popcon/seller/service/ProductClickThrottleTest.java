package com.popcon.seller.service;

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
import static org.mockito.Mockito.when;

/** [E-03] 같은 IP·같은 상품의 클릭은 일정 시간에 한 번만 센다. Redis 장애 때는 그대로 센다 */
class ProductClickThrottleTest {

    private static final String IP = "203.0.113.7";
    private static final String KEY = "popcon:seller:click:3:" + IP;
    private static final Duration TTL = Duration.ofMinutes(Policy.PRODUCT_CLICK_DEDUP_MINUTES);

    private ValueOperations<String, String> values;
    private ProductClickThrottle throttle;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        throttle = new ProductClickThrottle(redis);
    }

    @Test
    void 처음_누르면_세고_금방_다시_누르면_세지_않는다() {
        when(values.setIfAbsent(KEY, "1", TTL)).thenReturn(true, false);

        assertThat(throttle.shouldCount(3L, IP)).isTrue();
        assertThat(throttle.shouldCount(3L, IP)).isFalse();
    }

    @Test
    void Redis를_쓸_수_없으면_그대로_센다() {
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertThat(throttle.shouldCount(3L, IP)).isTrue();
    }

    @Test
    void IP를_알_수_없으면_그대로_센다() {
        assertThat(throttle.shouldCount(3L, null)).isTrue();
    }
}
