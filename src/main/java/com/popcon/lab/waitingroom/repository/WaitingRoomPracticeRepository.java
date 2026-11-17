package com.popcon.lab.waitingroom.repository;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

/** T-18 Redis commands for the atomic Lua practice flow. */
@Repository
@Profile("waiting-room-practice")
public class WaitingRoomPracticeRepository {

    // KEYS: queue, sequence counter, member's admission key. ARGV: member ID, operation.
    private static final DefaultRedisScript<List> JOIN_OR_READ = new DefaultRedisScript<>("""
            local token = redis.call('GET', KEYS[3])
            if token then
                return {'ADMITTED', token, redis.call('TTL', KEYS[3])}
            end

            local rank = redis.call('ZRANK', KEYS[1], ARGV[1])
            if not rank and ARGV[2] == 'join' then
                local sequence = redis.call('INCR', KEYS[2])
                redis.call('ZADD', KEYS[1], 'NX', sequence, ARGV[1])
                rank = redis.call('ZRANK', KEYS[1], ARGV[1])
            end

            if rank then
                return {'WAITING', rank}
            end
            return {'IDLE'}
            """, List.class);

    // Recheck the selected member at the head, then issue a token and remove that member together.
    private static final DefaultRedisScript<Long> ADMIT = new DefaultRedisScript<>("""
            local first = redis.call('ZRANGE', KEYS[1], 0, 0)[1]
            if first ~= ARGV[1] then
                return 0
            end

            local issued = redis.call('SET', KEYS[2], ARGV[2], 'NX', 'EX', ARGV[3])
            if not issued then
                return 0
            end
            redis.call('ZPOPMIN', KEYS[1])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;

    public WaitingRoomPracticeRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }


    public String firstMember(long scheduleId) {
        Set<String> first = redis.opsForZSet().range(prefix(scheduleId) + ":queue", 0, 0);
        return first == null || first.isEmpty() ? null : first.iterator().next();
    }

    public boolean admit(long scheduleId, long memberId, String token, Duration ttl) {
        Long issued = redis.execute(ADMIT, List.of(prefix(scheduleId) + ":queue", admissionKey(scheduleId, memberId)),
                Long.toString(memberId), token, Long.toString(ttl.toSeconds()));
        return Long.valueOf(1).equals(issued);
    }

    public String admissionToken(long scheduleId, long memberId) {
        return redis.opsForValue().get(admissionKey(scheduleId, memberId));
    }

    public List<?> readStatus(long scheduleId, long memberId, String operation) {
        String prefix = prefix(scheduleId);
        return Objects.requireNonNull(redis.execute(JOIN_OR_READ,
                List.of(prefix + ":queue", prefix + ":seq", admissionKey(scheduleId, memberId)),
                Long.toString(memberId), operation));
    }

    private static String prefix(long scheduleId) {
        return "study:spring:waiting-room:{" + scheduleId + "}";
    }

    private static String admissionKey(long scheduleId, long memberId) {
        return prefix(scheduleId) + ":entry:" + memberId;
    }
}
