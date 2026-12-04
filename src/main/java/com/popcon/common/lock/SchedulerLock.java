package com.popcon.common.lock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

/**
 * [공통] 다중 서버(@Scheduled) 중복 실행 방지용 Redis 분산 락.
 *
 * <p>Spring 서버 여러 대가 같은 주기 작업을 동시에 실행해 DB 락 경합이나 ES 중복 색인을 일으키지 않도록,
 * Redis {@code SET key value NX PX ttl}로 한 주기당 먼저 락을 잡은 서버 1대만 실행한다.
 * 작업이 빨리 끝나도 {@code holdDuration} 동안 락을 유지해 다른 노드의 시차 실행을 막고,
 * 리더 서버가 죽더라도 TTL 만료 후 다른 노드가 자동으로 이어받는다.
 */
@Component
public class SchedulerLock {
    private static final Logger log = LoggerFactory.getLogger(SchedulerLock.class);
    private static final String KEY_PREFIX = "popcon:lock:scheduler:";

    private final StringRedisTemplate redis;
    private final String instanceId = UUID.randomUUID().toString();

    @Autowired
    public SchedulerLock(ObjectProvider<StringRedisTemplate> redisProvider) {
        this.redis = redisProvider.getIfAvailable();
    }

    /** 테스트·단일 노드용: Redis 없이 바로 실행한다 */
    public static SchedulerLock noop() {
        return new SchedulerLock((StringRedisTemplate) null);
    }

    SchedulerLock(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * 락을 잡은 경우에만 {@code action}을 실행한다.
     *
     * @param jobName      작업 고유 이름 (Redis 키 접미사)
     * @param holdDuration 락 유지 시간 (스케줄 주기보다 약간 짧게 설정)
     * @param action       실행할 배치 작업
     * @return 락을 잡아 실행했으면 {@code true}, 다른 서버가 선점 중이면 {@code false}
     */
    public boolean tryRun(String jobName, Duration holdDuration, Runnable action) {
        if (redis == null) {
            action.run();
            return true;
        }
        String key = KEY_PREFIX + jobName;
        Boolean acquired;
        try {
            acquired = redis.opsForValue().setIfAbsent(key, instanceId, holdDuration);
        } catch (DataAccessException e) {
            log.warn("[SchedulerLock] Redis 락 획득 실패 (job={}): {}", jobName, e.getMessage());
            return false;
        }
        if (!Boolean.TRUE.equals(acquired)) {
            return false;
        }
        action.run();
        return true;
    }
}
