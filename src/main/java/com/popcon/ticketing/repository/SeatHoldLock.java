package com.popcon.ticketing.repository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * [T-06] 좌석 선점 앞단 Redis 분산 락 (원자적 다중 좌석 Lua 스크립트).
 *
 * <p>인기 좌석에 수백 명이 동시에 몰릴 때 DB 커넥션과 {@code FOR UPDATE} 행 락 경합을 줄이기 위해,
 * Redis에서 좌석 묶음 단위로 1등 요청만 통과시키고 나머지 경합 요청은 DB 트랜잭션을 열기 전에
 * 즉시 409(대체 좌석 추천 포함)로 돌려보낸다.
 *
 * <p>기준 데이터는 항상 DB(공통 규칙 8)이므로, Redis가 잠시 끊기면 락을 우회해
 * 기존 MySQL {@code FOR UPDATE NOWAIT}로 정상 처리한다.
 */
@Repository
public class SeatHoldLock {
    private static final Logger log = LoggerFactory.getLogger(SeatHoldLock.class);
    private static final String KEY_PREFIX = "popcon:lock:seat:";
    private static final String LOCK_TTL_MILLIS = "5000";
    static final String BYPASS_TOKEN = "__BYPASS__";

    /** 요청한 모든 좌석이 비어 있을 때만 원자적으로 전부 잠근다. 하나라도 잠겨 있으면 그 인덱스(1-based)를 돌려준다. */
    private static final DefaultRedisScript<Long> ACQUIRE_SCRIPT = new DefaultRedisScript<>(
            """
            for i = 1, #KEYS do
              if redis.call('EXISTS', KEYS[i]) == 1 then
                return i
              end
            end
            for i = 1, #KEYS do
              redis.call('SET', KEYS[i], ARGV[1], 'PX', ARGV[2])
            end
            return 0
            """,
            Long.class);

    /** 본인이 잡은 토큰과 일치하는 좌석 락만 안전하게 해제한다. */
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            """
            for i = 1, #KEYS do
              if redis.call('GET', KEYS[i]) == ARGV[1] then
                redis.call('DEL', KEYS[i])
              end
            end
            return 1
            """,
            Long.class);

    private final StringRedisTemplate redis;

    @Autowired
    public SeatHoldLock(ObjectProvider<StringRedisTemplate> redisProvider) {
        this.redis = redisProvider.getIfAvailable();
    }

    SeatHoldLock(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public static SeatHoldLock noop() {
        return new SeatHoldLock((StringRedisTemplate) null);
    }

    /**
     * 좌석 묶음에 대한 Redis 분산 락 획득을 시도한다.
     *
     * @return 획득 성공 시 소유 토큰(해제에 사용), Redis 미사용·장애 시 우회 토큰, 이미 다른 요청이 선점 중이면 {@code null}
     */
    public String tryAcquire(long layoutId, List<Long> seatIds) {
        if (redis == null || seatIds == null || seatIds.isEmpty()) {
            return BYPASS_TOKEN;
        }
        List<String> keys = keys(layoutId, seatIds);
        String token = UUID.randomUUID().toString();
        try {
            Long result = redis.execute(ACQUIRE_SCRIPT, keys, token, LOCK_TTL_MILLIS);
            if (result != null && result == 0L) {
                return token;
            }
            return null;
        } catch (DataAccessException e) {
            // Redis 일시 장애 시 DB FOR UPDATE NOWAIT로 안전하게 폴백한다
            log.warn("[T-06] 좌석 Redis 락 획득 실패, DB 잠금으로 진행 layoutId={} seats={}: {}",
                    layoutId, seatIds, e.getMessage());
            return BYPASS_TOKEN;
        }
    }

    /** 본인이 획득한 좌석 락을 해제한다. */
    public void release(long layoutId, List<Long> seatIds, String token) {
        if (redis == null || token == null || BYPASS_TOKEN.equals(token) || seatIds == null || seatIds.isEmpty()) {
            return;
        }
        try {
            redis.execute(RELEASE_SCRIPT, keys(layoutId, seatIds), token);
        } catch (DataAccessException e) {
            // TTL(5초) 뒤 자동 만료되므로 예외를 전파하지 않는다
            log.warn("[T-06] 좌석 Redis 락 해제 실패(TTL 자동 만료) layoutId={} seats={}: {}",
                    layoutId, seatIds, e.getMessage());
        }
    }

    private static List<String> keys(long layoutId, List<Long> seatIds) {
        return seatIds.stream().map(id -> KEY_PREFIX + layoutId + ":" + id).toList();
    }
}
