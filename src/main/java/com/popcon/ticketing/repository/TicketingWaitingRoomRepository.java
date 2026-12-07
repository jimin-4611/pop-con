package com.popcon.ticketing.repository;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.TicketingWaitingStatus.State;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import static java.nio.charset.StandardCharsets.UTF_8;

@Repository
public class TicketingWaitingRoomRepository {
    private static final String ACTIVE_ROOMS = "popcon:ticketing:waiting-room:active";
    private static final String RECOVERY_SCRIPT = readScript("recovery");
    private static final String RECOVERY_GRACE_MILLIS = arg(
            Duration.ofSeconds(Policy.WAITING_ROOM_RECOVERY_GRACE_SECONDS).toMillis());
    private static final DefaultRedisScript<List> STATUS = script("status", List.class);
    private static final DefaultRedisScript<Long> ADMIT = script("admit", Long.class);

    private final StringRedisTemplate redis;

    public TicketingWaitingRoomRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public record Snapshot(State state, long rank, long initialAdmitted, long nextAt, long recoveryUntil) {}

    public void rememberRoom(long ticketingId, long closesAt) {
        redis.opsForZSet().add(ACTIVE_ROOMS, arg(ticketingId), closesAt);
    }

    public Set<String> activeRoomIds(long now) {
        redis.opsForZSet().removeRangeByScore(ACTIVE_ROOMS, Double.NEGATIVE_INFINITY, now);
        Set<String> active = redis.opsForZSet().range(ACTIVE_ROOMS, 0, -1);
        return active == null ? Set.of() : active;
    }

    /** [T-18] 회차 대기실에 줄 선 사람 수 */
    public long waitingCount(long ticketingId) {
        Long size = redis.opsForZSet().zCard(keys(ticketingId).getFirst());
        return size == null ? 0 : size;
    }

    public Snapshot status(long ticketingId, long memberId, long now, boolean join, long closesAt,
                           long admissionTtl, long heartbeatTimeout) {
        List<?> result = redis.execute(STATUS, keys(ticketingId), arg(memberId), arg(now),
                join ? "join" : "status", arg(closesAt), arg(admissionTtl), arg(heartbeatTimeout),
                RECOVERY_GRACE_MILLIS);
        if (result == null || result.isEmpty()) {
            throw new IllegalStateException("Redis waiting room status is missing");
        }
        State state = State.valueOf((String) result.getFirst());
        return state == State.WAITING
                ? new Snapshot(state, number(result, 1), number(result, 2), number(result, 3), number(result, 4))
                : new Snapshot(state, 0, 0, 0, 0);
    }

    public void admit(long ticketingId, long now, int initialLimit, int batchLimit, long interval,
                      long admissionTtl, long heartbeatTimeout, long closesAt) {
        redis.execute(ADMIT, keys(ticketingId), arg(now), arg(initialLimit), arg(batchLimit),
                arg(interval), arg(admissionTtl), arg(heartbeatTimeout), arg(closesAt), RECOVERY_GRACE_MILLIS);
    }

    /** [T-06] 입장 허용(admitted) 유효시간 안인지. 좌석 화면 입장 토큰 검증용 */
    public boolean isAdmitted(long ticketingId, long memberId, long now) {
        Double untilAt = redis.opsForZSet().score(keys(ticketingId).get(2), arg(memberId));
        return untilAt != null && now < untilAt;
    }

    /**
     * [T-18] 입장 허용을 받았지만 유효시간이 지났는지 (선점 거부 안내를 "입장 시간 지남"과 "먼저 입장"으로 나눈다).
     * 지난 입장 기록은 admit 스크립트가 유효시간만큼 더 남겨 둔 뒤 지운다. 그 뒤에는 입장한 적 없는 것으로 본다
     */
    public boolean hasExpiredAdmission(long ticketingId, long memberId, long now) {
        Double untilAt = redis.opsForZSet().score(keys(ticketingId).get(2), arg(memberId));
        return untilAt != null && now >= untilAt;
    }

    private static long number(List<?> values, int index) {
        return ((Number) values.get(index)).longValue();
    }

    private static String arg(long number) {
        return Long.toString(number);
    }

    private static List<String> keys(long ticketingId) {
        String base = "popcon:ticketing:{" + ticketingId + "}:waiting-room:";
        return List.of(base + "queue", base + "heartbeat", base + "admitted", base + "state");
    }

    private static <T> DefaultRedisScript<T> script(String action, Class<T> type) {
        return new DefaultRedisScript<>(RECOVERY_SCRIPT + "\n" + readScript(action), type);
    }

    private static String readScript(String action) {
        String path = "redis/ticketing-room-" + action + ".lua";
        try {
            return new ClassPathResource(path).getContentAsString(UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read Redis script: " + path, e);
        }
    }
}
