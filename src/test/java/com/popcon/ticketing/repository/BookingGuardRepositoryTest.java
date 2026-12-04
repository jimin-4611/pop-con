package com.popcon.ticketing.repository;

import com.popcon.common.constant.Policy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * [T-06] 선점 요청 제한: Redis 스크립트 한 번으로 판정하고, 회원별 키와 정책값(10초·5회)을 넘긴다.
 * 창 계산 자체는 BookingGuardRepositoryRedisIntegrationTest가 실제 Redis로 확인한다.
 */
class BookingGuardRepositoryTest {
    private static final long MEMBER = 42L;
    private static final long NOW = 1_800_000_000_000L;

    private StringRedisTemplate redis;
    private BookingGuardRepository guard;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        guard = new BookingGuardRepository(redis);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void 스크립트가_1을_주면_통과하고_회원별_키와_정책값을_넘긴다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(1L);

        assertThat(guard.tryAcquireHoldRate(MEMBER, NOW)).isTrue();

        ArgumentCaptor<List> keys = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(redis).execute(any(RedisScript.class), keys.capture(), args.capture());
        assertThat(keys.getValue()).containsExactly(BookingGuardRepository.holdRateKey(MEMBER));
        Object[] values = args.getValue();
        assertThat(values).hasSize(4);
        assertThat(values[0]).isEqualTo(Long.toString(NOW));
        assertThat(values[1]).isEqualTo(Long.toString(Policy.HOLD_RATE_LIMIT_WINDOW_SECONDS * 1000L));
        assertThat(values[2]).isEqualTo(Integer.toString(Policy.HOLD_RATE_LIMIT_COUNT));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 스크립트가_0을_주면_막는다() {
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(0L);

        assertThat(guard.tryAcquireHoldRate(MEMBER, NOW)).isFalse();
    }
}
