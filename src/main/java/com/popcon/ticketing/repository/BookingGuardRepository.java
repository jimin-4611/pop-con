package com.popcon.ticketing.repository;

import com.popcon.common.constant.Policy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;

/** [T-06][T-07] Redis로 하는 빠른 판정: 회원별 선점 요청 빈도, 결제 시작 시 선점 연장 1회 */
@Repository
public class BookingGuardRepository {
    private final StringRedisTemplate redis;

    public BookingGuardRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 회원당 10초 고정 창에서 5회까지. Spring이 여러 대여도 Redis 카운터 하나를 같이 센다 */
    public boolean tryAcquireHoldRate(long memberId, long nowMillis) {
        long window = nowMillis / (Policy.HOLD_RATE_LIMIT_WINDOW_SECONDS * 1000L);
        String key = "popcon:ticketing:hold-rate:" + memberId + ":" + window;
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1) {
            redis.expire(key, Duration.ofSeconds(Policy.HOLD_RATE_LIMIT_WINDOW_SECONDS + 1L));
        }
        return count != null && count <= Policy.HOLD_RATE_LIMIT_COUNT;
    }

    /** 처음 호출한 한 번만 true. 결제 버튼을 다시 눌러도 선점을 또 늘리지 않는다 */
    public boolean markPaymentExtension(long reservationId) {
        Boolean first = redis.opsForValue().setIfAbsent("popcon:ticketing:payment-extended:" + reservationId, "1",
                Duration.ofMinutes(Policy.SEAT_HOLD_MINUTES + Policy.PAYMENT_LIMIT_MINUTES + 10L));
        return Boolean.TRUE.equals(first);
    }
}
