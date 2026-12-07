package com.popcon.lab.waitingroom.repository;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

/** T-18 Redis keys and commands used by the lesson. */
@Repository
public class WaitingRoomLessonRepository {

    // 입장 허용 확인과 줄 넣기를 한 스크립트로: 확인한 뒤 줄에 넣기 전에 입장 허용(SET 후 ZREM)이 끼어들어
    // 이미 입장한 회원이 줄에 다시 들어가는 일을 막는다.
    // KEYS: 줄, 순번 카운터, 회원의 입장 허용 키. ARGV: 회원 ID. 반환: 새로 줄에 넣었으면 1
    private static final DefaultRedisScript<Long> JOIN = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[3]) == 1 or redis.call('ZSCORE', KEYS[1], ARGV[1]) then
                return 0
            end
            redis.call('ZADD', KEYS[1], 'NX', redis.call('INCR', KEYS[2]), ARGV[1])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;

    public WaitingRoomLessonRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 입장 허용을 받지 않았고 줄에도 없을 때만 줄 끝에 넣는다. 넣었으면 true */
    public boolean joinUnlessAdmitted(long roomId, String memberId) {
        String key = queueKey(roomId);
        Long joined = redis.execute(JOIN, List.of(key, key + ":seq", entryKey(roomId, memberId)), memberId);
        return Long.valueOf(1).equals(joined);
    }

    public Long rank(long roomId, String memberId) {
        return redis.opsForZSet().rank(queueKey(roomId), memberId);
    }

    public String firstMember(long roomId) {
        Set<String> members = redis.opsForZSet().range(queueKey(roomId), 0, 0);
        return members == null || members.isEmpty() ? null : members.iterator().next();
    }

    public boolean saveAdmission(long roomId, String memberId, String token, Duration ttl) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(entryKey(roomId, memberId), token, ttl));
    }

    public void remove(long roomId, String memberId) {
        redis.opsForZSet().remove(queueKey(roomId), memberId);
    }

    public boolean hasAdmission(long roomId, String memberId) {
        return redis.opsForValue().get(entryKey(roomId, memberId)) != null;
    }

    // 해시 태그 {roomId}: 스크립트가 쓰는 키가 Redis Cluster에서도 같은 슬롯에 있게
    static String queueKey(long roomId) {
        return "study:waiting-room:{" + roomId + "}";
    }

    static String entryKey(long roomId, String memberId) {
        return "study:entry:{" + roomId + "}:" + memberId;
    }
}
