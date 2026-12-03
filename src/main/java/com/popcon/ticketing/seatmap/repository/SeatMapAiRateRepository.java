package com.popcon.ticketing.seatmap.repository;

import com.popcon.common.constant.Policy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;

/** [T-02] AI 사진 분석 호출 수를 Redis로 센다. 회원당 1시간 고정 창 (BookingGuardRepository와 같은 방식) */
@Repository
public class SeatMapAiRateRepository {
    private static final long WINDOW_MILLIS = Duration.ofHours(1).toMillis();
    // TODO(확인 필요): 대화 횟수 한도는 설계서에 없어 임시로 정한 값이다. 정해지면 Policy(공통)로 옮긴다
    public static final int CHAT_PER_HOUR = 60;

    /**
     * 구역을 확대해 다시 세는 호출 한도. 사진 분석 한 번이 구역 수(최대 60)만큼 부르므로 사진 분석 한도 × 60으로 둔다.
     * TODO(확인 필요): 설계서에 없어 임시로 정한 값이다. 정해지면 Policy(공통)로 옮긴다
     */
    public static final int SECTION_COUNT_PER_HOUR = Policy.SEAT_MAP_AI_PER_HOUR * 60;
    private final StringRedisTemplate redis;

    public SeatMapAiRateRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean tryAcquire(long memberId, long nowMillis) {
        return tryAcquire("popcon:ticketing:seat-map-ai-rate:", memberId, nowMillis, Policy.SEAT_MAP_AI_PER_HOUR);
    }

    /** 대화로 배치도 만들기는 사진 분석과 따로 센다 (한 번 만들 때 여러 번 주고받는다) */
    public boolean tryAcquireChat(long memberId, long nowMillis) {
        return tryAcquire("popcon:ticketing:seat-map-ai-chat-rate:", memberId, nowMillis, CHAT_PER_HOUR);
    }

    /** 구역 하나를 확대해 다시 세는 호출 */
    public boolean tryAcquireSectionCount(long memberId, long nowMillis) {
        return tryAcquire("popcon:ticketing:seat-map-ai-section-rate:", memberId, nowMillis, SECTION_COUNT_PER_HOUR);
    }

    private boolean tryAcquire(String prefix, long memberId, long nowMillis, int limit) {
        String key = prefix + memberId + ":" + nowMillis / WINDOW_MILLIS;
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1) {
            redis.expire(key, Duration.ofMillis(WINDOW_MILLIS).plusMinutes(1));
        }
        return count != null && count <= limit;
    }
}
