package com.popcon.systemstatus.service;

import com.popcon.systemstatus.dto.SystemStatus.Instance;
import com.popcon.systemstatus.dto.SystemStatus.State;
import com.popcon.ticketing.service.ServerLoadMonitor;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * [A] 메인 앱 서버마다 자기가 받은 요청·쿼리 수를 Redis에 적어 둔다. 상태 화면은 어느 서버가 답하든 전체 서버를 본다.
 * Redis가 없으면 답한 서버 한 대만 보인다.
 */
@Component
public class InstanceReporter {
    /** 보고 간격 */
    static final long REPORT_MS = 3_000;
    /** 이만큼 보고가 없으면 멈춘 서버로 본다 */
    static final long SILENT_MS = 10_000;
    /** 멈춘 서버를 이만큼 지나면 목록에서 지운다 (서버 수를 줄인 경우) */
    static final long FORGET_MS = 10 * 60_000;

    private static final String INSTANCES = "popcon:system:instances";
    private static final String REPORT_PREFIX = "popcon:system:instance:";

    private final StringRedisTemplate redis;
    private final TrafficCounter traffic;
    private final String instanceId;
    private volatile Instance mine;
    private volatile boolean leaving;

    public InstanceReporter(StringRedisTemplate redis, TrafficCounter traffic, ServerLoadMonitor monitor) {
        this.redis = redis;
        this.traffic = traffic;
        this.instanceId = monitor.instanceId();
        this.mine = new Instance(instanceId, State.UP, 0, 0, System.currentTimeMillis(), true);
    }

    @Scheduled(fixedDelay = REPORT_MS)
    public void report() {
        long now = System.currentTimeMillis();
        Instance sample = new Instance(instanceId, State.UP, traffic.perMinute(RequestCountFilter.KEY, now),
                traffic.perMinute(QueryCountInterceptor.KEY, now), now, true);
        mine = sample;
        if (leaving) return;
        try {
            String key = REPORT_PREFIX + instanceId;
            redis.opsForHash().putAll(key, Map.of(
                    "http", Long.toString(sample.requestsPerMinute()),
                    "sql", Long.toString(sample.queriesPerMinute()),
                    "at", Long.toString(now)));
            redis.expire(key, Duration.ofMillis(FORGET_MS));
            redis.opsForZSet().add(INSTANCES, instanceId, now);
        } catch (RuntimeException ignored) {
            // Redis가 없어도 이 서버 값은 mine으로 보여 준다
        }
    }

    /** 이 서버가 마지막으로 잰 값 */
    public Instance mine() {
        return mine;
    }

    /**
     * 정상 종료할 때는 목록에서 빠진다. 갑자기 죽은 서버만 DOWN으로 남는다.
     * 종료 시작 신호에서 지운다: 빈을 없앨 때(@PreDestroy)는 Redis 연결이 이미 닫혀 있다
     */
    @EventListener(ContextClosedEvent.class)
    public void leave() {
        leaving = true;
        try {
            redis.opsForZSet().remove(INSTANCES, instanceId);
            redis.delete(REPORT_PREFIX + instanceId);
        } catch (RuntimeException ignored) {
            // 못 지워도 FORGET_MS 뒤에 사라진다
        }
    }

    /** 최근에 보고한 서버 전부. 보고가 끊긴 서버는 DOWN으로 남긴다 */
    public List<Instance> all(long now) {
        List<Instance> found = new ArrayList<>();
        try {
            redis.opsForZSet().removeRangeByScore(INSTANCES, Double.NEGATIVE_INFINITY, now - FORGET_MS);
            Set<String> ids = redis.opsForZSet().range(INSTANCES, 0, -1);
            for (String id : ids == null ? Set.<String>of() : ids) {
                if (id.equals(instanceId)) continue;
                Map<Object, Object> fields = redis.opsForHash().entries(REPORT_PREFIX + id);
                long at = number(fields, "at");
                boolean alive = now - at < SILENT_MS;
                found.add(new Instance(id, alive ? State.UP : State.DOWN,
                        alive ? number(fields, "http") : 0, alive ? number(fields, "sql") : 0, at, false));
            }
        } catch (RuntimeException ignored) {
            found.clear();
        }
        found.add(mine);
        found.sort(Comparator.comparing(Instance::id));
        return found;
    }

    private static long number(Map<Object, Object> fields, String name) {
        Object value = fields.get(name);
        return value == null ? 0 : Long.parseLong(value.toString());
    }
}
