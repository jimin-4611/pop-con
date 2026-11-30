package com.popcon.ticketing.seatmap.repository;

import com.popcon.common.constant.Policy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;

/** [T-02] AI 사진 분석 호출 수를 Redis로 센다. 회원당 1시간 고정 창 (BookingGuardRepository와 같은 방식) */
@Repository
public class SeatMapAiRateRepository {
    private static final long WINDOW_MILLIS = Duration.ofHours(1).toMillis();

    private final StringRedisTemplate redis;

    public SeatMapAiRateRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean tryAcquire(long memberId, long nowMillis) {
        String key = "popcon:ticketing:seat-map-ai-rate:" + memberId + ":" + nowMillis / WINDOW_MILLIS;
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1) {
            redis.expire(key, Duration.ofMillis(WINDOW_MILLIS).plusMinutes(1));
        }
        return count != null && count <= Policy.SEAT_MAP_AI_PER_HOUR;
    }
}
