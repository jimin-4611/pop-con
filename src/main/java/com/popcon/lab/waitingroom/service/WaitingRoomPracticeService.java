package com.popcon.lab.waitingroom.service;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

/** T-18 practice service for joining, reading and admitting members from a Redis queue. */
@Service
@Profile("waiting-room-practice")
public class WaitingRoomPracticeService {

    private static final Duration ADMISSION_TTL = Duration.ofMinutes(10);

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

    public WaitingRoomPracticeService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public Status join(long scheduleId, long memberId) {
        return readStatus(scheduleId, memberId, "join");
    }

    public Status status(long scheduleId, long memberId) {
        return readStatus(scheduleId, memberId, "read");
    }

    /** Call when the caller can admit one member. A concurrent caller may take the same head first. */
    public Optional<Long> admitNext(long scheduleId) {
        String queueKey = prefix(scheduleId) + ":queue";
        Set<String> first = redis.opsForZSet().range(queueKey, 0, 0);
        if (first == null || first.isEmpty()) {
            return Optional.empty();
        }

        String member = first.iterator().next();
        long memberId = Long.parseLong(member);
        String token = UUID.randomUUID().toString();
        Long issued = redis.execute(ADMIT, List.of(queueKey, admissionKey(scheduleId, memberId)),
                member, token, Long.toString(ADMISSION_TTL.toSeconds()));
        return Long.valueOf(1).equals(issued) ? Optional.of(memberId) : Optional.empty();
    }

    public boolean hasAdmission(long scheduleId, long memberId, String token) {
        return token != null && token.equals(redis.opsForValue().get(admissionKey(scheduleId, memberId)));
    }

    private Status readStatus(long scheduleId, long memberId, String operation) {
        String prefix = prefix(scheduleId);
        List<?> result = Objects.requireNonNull(redis.execute(JOIN_OR_READ,
                List.of(prefix + ":queue", prefix + ":seq", admissionKey(scheduleId, memberId)),
                Long.toString(memberId), operation));

        State state = State.valueOf((String) result.getFirst());
        return switch (state) {
            case IDLE -> new Status(state, null, null, null);
            case WAITING -> new Status(state, (Long) result.get(1), null, null);
            case ADMITTED -> new Status(state, null, (String) result.get(1), (Long) result.get(2));
        };
    }

    private static String prefix(long scheduleId) {
        return "study:spring:waiting-room:{" + scheduleId + "}";
    }

    private static String admissionKey(long scheduleId, long memberId) {
        return prefix(scheduleId) + ":entry:" + memberId;
    }

    public enum State {
        IDLE, WAITING, ADMITTED
    }

    public record Status(State state, Long ahead, String admissionToken, Long remainingSeconds) {
    }
}
