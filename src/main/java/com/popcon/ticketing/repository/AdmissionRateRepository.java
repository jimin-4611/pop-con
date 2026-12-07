package com.popcon.ticketing.repository;

import com.popcon.ticketing.domain.ServerLoad;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * [T-18] 서버별 부하 보고와 전체 입장 속도를 Redis에 둔다. 서버 여러 대가 같은 값을 보고 입장시킨다.
 * 입장 속도는 빠른 판정용 값이라 DB에 두지 않는다 (Redis가 비면 시작값부터 다시 조절한다).
 */
@Repository
public class AdmissionRateRepository {
    private static final String LOAD_PREFIX = "popcon:server-load:";
    private static final String INSTANCES = "popcon:server-load:instances";
    private static final String RATE = "popcon:ticketing:waiting-room:admission-rate";
    private static final String LOCK = "popcon:ticketing:waiting-room:admission-rate:lock";

    private final StringRedisTemplate redis;

    public AdmissionRateRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 조절 결과. rooms: 입장 대상 회차 수, 판매 중이고 줄 선 사람이 있는 회차 (입장 속도를 나눠 쓴다). lastDecreaseAt: 마지막으로 속도를 낮춘 시각 */
    public record RateState(int rate, String verdict, String reason, int rooms, long updatedAt, long lastDemandAt,
                            long lastDecreaseAt) {}

    public void publish(ServerLoad load, Duration ttl) {
        String key = LOAD_PREFIX + load.instanceId();
        Map<String, String> fields = new HashMap<>();
        fields.put("requests", Long.toString(load.requests()));
        fields.put("p95", Long.toString(load.p95Millis()));
        fields.put("inFlight", Integer.toString(load.inFlight()));
        fields.put("dbActive", Integer.toString(load.dbActive()));
        fields.put("dbMax", Integer.toString(load.dbMax()));
        fields.put("dbWaiting", Integer.toString(load.dbWaiting()));
        fields.put("cpu", Double.toString(load.cpu()));
        fields.put("at", Long.toString(load.reportedAt()));
        redis.opsForHash().putAll(key, fields);
        redis.expire(key, ttl);
        redis.opsForZSet().add(INSTANCES, load.instanceId(), load.reportedAt());
    }

    /** 유효 시간 안에 보고한 서버들. 꺼진 서버는 빠진다 */
    public List<ServerLoad> recentLoads(long now, Duration ttl) {
        redis.opsForZSet().removeRangeByScore(INSTANCES, Double.NEGATIVE_INFINITY, now - ttl.toMillis());
        Set<String> ids = redis.opsForZSet().range(INSTANCES, 0, -1);
        if (ids == null) return List.of();
        List<ServerLoad> loads = new ArrayList<>();
        for (String id : ids) {
            Map<Object, Object> f = redis.opsForHash().entries(LOAD_PREFIX + id);
            if (f.isEmpty()) continue;
            loads.add(new ServerLoad(id, longOf(f, "requests"), longOf(f, "p95"), (int) longOf(f, "inFlight"),
                    (int) longOf(f, "dbActive"), (int) longOf(f, "dbMax"), (int) longOf(f, "dbWaiting"),
                    Double.parseDouble(String.valueOf(f.getOrDefault("cpu", "-1"))), longOf(f, "at")));
        }
        loads.sort(Comparator.comparing(ServerLoad::instanceId));
        return loads;
    }

    public RateState rate() {
        Map<Object, Object> f = redis.opsForHash().entries(RATE);
        if (f.isEmpty()) return null;
        return new RateState((int) longOf(f, "rate"), String.valueOf(f.get("verdict")), String.valueOf(f.get("reason")),
                (int) longOf(f, "rooms"), longOf(f, "updatedAt"), longOf(f, "lastDemandAt"),
                longOf(f, "lastDecreaseAt"));
    }

    public void saveRate(RateState state) {
        redis.opsForHash().putAll(RATE, Map.of(
                "rate", Integer.toString(state.rate()),
                "verdict", state.verdict(),
                "reason", state.reason(),
                "rooms", Integer.toString(state.rooms()),
                "updatedAt", Long.toString(state.updatedAt()),
                "lastDemandAt", Long.toString(state.lastDemandAt()),
                "lastDecreaseAt", Long.toString(state.lastDecreaseAt())));
    }

    /** 이번 조절 주기를 맡을 서버 한 대를 고른다. 주기보다 조금 짧게 잡아 다음 주기에는 다시 경쟁한다 */
    public boolean tryLead(String instanceId, Duration hold) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(LOCK, instanceId, hold));
    }

    private static long longOf(Map<Object, Object> fields, String name) {
        Object value = fields.get(name);
        return value == null ? 0 : Long.parseLong(value.toString());
    }
}
