package com.popcon.lab.waitingroom.repository;

import java.time.Duration;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/** T-18 Redis keys and commands used by the lesson. */
@Repository
public class WaitingRoomLessonRepository {

    private final StringRedisTemplate redis;

    public WaitingRoomLessonRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void enqueue(long roomId, String memberId) {
        String key = queueKey(roomId);
        long score = redis.opsForValue().increment(key + ":seq");
        redis.opsForZSet().addIfAbsent(key, memberId, score);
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

    private static String queueKey(long roomId) {
        return "study:waiting-room:" + roomId;
    }

    private static String entryKey(long roomId, String memberId) {
        return "study:entry:" + roomId + ":" + memberId;
    }
}
