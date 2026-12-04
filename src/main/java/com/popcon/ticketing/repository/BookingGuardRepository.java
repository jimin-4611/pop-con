package com.popcon.ticketing.repository;

import com.popcon.common.constant.Policy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** [T-06][T-07] Redis로 하는 빠른 판정: 회원별 선점 요청 빈도, 결제 시작 시 선점 연장 1회 */
@Repository
public class BookingGuardRepository {
    /**
     * 미끄러지는 창(sliding window): 정렬 집합에 요청 시각을 점수로 넣는다.
     * 창보다 오래된 요청을 지우고 → 남은 수가 한도 미만이면 이번 요청을 넣는다. 스크립트 하나라 서버가 여러 대여도 원자적이다.
     * KEYS[1] 회원별 키 / ARGV[1] 지금(ms) ARGV[2] 창 길이(ms) ARGV[3] 한도 ARGV[4] 이번 요청 구분값
     * 거부된 요청은 넣지 않는다 (계속 눌러도 막히는 시간이 늘어나지 않는다).
     */
    private static final DefaultRedisScript<Long> HOLD_RATE = new DefaultRedisScript<>("""
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - window)
            if redis.call('ZCARD', KEYS[1]) >= tonumber(ARGV[3]) then
              return 0
            end
            redis.call('ZADD', KEYS[1], now, ARGV[4])
            redis.call('PEXPIRE', KEYS[1], window)
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;

    public BookingGuardRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * 회원당 어느 10초를 잡아도 5회까지 (미끄러지는 창). Spring이 여러 대여도 Redis 키 하나를 같이 센다.
     * 예전의 고정 창은 창이 바뀌는 순간 앞뒤로 5회씩, 짧은 시간에 10회가 통과했다.
     */
    public boolean tryAcquireHoldRate(long memberId, long nowMillis) {
        String key = holdRateKey(memberId);
        Long allowed = redis.execute(HOLD_RATE, List.of(key),
                Long.toString(nowMillis),
                Long.toString(Policy.HOLD_RATE_LIMIT_WINDOW_SECONDS * 1000L),
                Integer.toString(Policy.HOLD_RATE_LIMIT_COUNT),
                nowMillis + ":" + UUID.randomUUID());
        return allowed != null && allowed == 1L;
    }

    /** 예전 고정 창 키(…:{회원}:{창 번호}, 문자열)와 이름이 겹치지 않게 접미사를 붙인다 */
    static String holdRateKey(long memberId) {
        return "popcon:ticketing:hold-rate:" + memberId + ":sliding";
    }

    /** 처음 호출한 한 번만 true. 결제 버튼을 다시 눌러도 선점을 또 늘리지 않는다 */
    public boolean markPaymentExtension(long reservationId) {
        Boolean first = redis.opsForValue().setIfAbsent("popcon:ticketing:payment-extended:" + reservationId, "1",
                Duration.ofMinutes(Policy.SEAT_HOLD_MINUTES + Policy.PAYMENT_LIMIT_MINUTES + 10L));
        return Boolean.TRUE.equals(first);
    }
}
