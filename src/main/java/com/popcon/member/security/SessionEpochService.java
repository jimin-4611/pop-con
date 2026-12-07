package com.popcon.member.security;

import com.popcon.common.constant.Policy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationEventPublisherAware;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * [M-03][M-05][A-02] 세션 무효화 기준 시각(세션 에포크).
 * 회원별 세션 목록이 없으므로, 비밀번호 재설정·변경·탈퇴·관리자 정지·권한 변경 때
 * Redis에 "이 시각 전에 로그인한 세션은 무효"라는 기준 시각만 적어 둔다 (스키마 변경 없음).
 * {@link SessionEpochFilter}가 요청마다 세션의 로그인 시각과 비교해 오래된 세션을 끊는다.
 * <ul>
 *   <li>세션의 로그인 시각 = 세션 속성 {@link #SESSION_ATTRIBUTE}(로그인할 때 찍는다), 없으면 세션 생성 시각</li>
 *   <li>요청마다 Redis를 읽지 않도록 서버 안에서 {@link Policy#SESSION_EPOCH_LOCAL_CACHE_MILLIS} 동안 기억한다</li>
 *   <li>Redis를 읽지 못하면 세션을 끊지 않는다 (로그인이 통째로 막히지 않게). 기준은 DB가 아니라 빠른 판정용이다</li>
 * </ul>
 */
@Component
public class SessionEpochService implements ApplicationEventPublisherAware {

    /** 세션에 찍는 로그인(또는 본인 확인) 시각. epoch millis (Long) */
    public static final String SESSION_ATTRIBUTE = "popcon.session.verifiedAt";

    private static final Logger log = LoggerFactory.getLogger(SessionEpochService.class);
    private static final Duration TTL = Duration.ofMinutes(Policy.SESSION_EPOCH_TTL_MINUTES);

    private final StringRedisTemplate redis;
    private final LongSupplier clock;
    private final ConcurrentHashMap<Long, Cached> cache = new ConcurrentHashMap<>();
    private volatile long lastWarnedAt;
    /** 세션을 끊었다고 알릴 곳 (알림 SSE 닫기). 스프링 밖에서 만든 객체(테스트)는 없다 */
    private ApplicationEventPublisher events;

    private record Cached(long epoch, long loadedAt) {
    }

    @Autowired
    public SessionEpochService(StringRedisTemplate redis) {
        this(redis, System::currentTimeMillis);
    }

    SessionEpochService(StringRedisTemplate redis, LongSupplier clock) {
        this.redis = redis;
        this.clock = clock;
    }

    @Override
    public void setApplicationEventPublisher(ApplicationEventPublisher events) {
        this.events = events;
    }

    static String key(long memberId) {
        return "popcon:member:" + memberId + ":session-epoch";
    }

    /** 로그인에 성공한 세션에 로그인 시각을 찍는다. 로그인 전에 만들어진 세션(생성 시각이 오래됨)도 새 로그인으로 인정된다 */
    public static void stamp(HttpServletRequest request) {
        try {
            request.getSession().setAttribute(SESSION_ATTRIBUTE, System.currentTimeMillis());
        } catch (IllegalStateException e) {
            // 응답이 이미 나갔거나 세션이 끊긴 경우. 세션 생성 시각으로 판정하므로 넘어간다
            log.debug("[M] 세션 로그인 시각을 찍지 못했습니다: {}", e.getMessage());
        }
    }

    /** 이 회원의 지금까지의 세션을 모두 무효로 한다. 다른 서버는 최대 캐시 시간만큼 늦게 반영한다 */
    public long revoke(long memberId) {
        long epoch = clock.getAsLong();
        store(memberId, epoch);
        return epoch;
    }

    /**
     * 지금 요청을 보낸 브라우저의 세션만 남기고 나머지를 무효로 한다 (비밀번호 변경).
     * 기준 시각을 Redis에 적기 전에 이 세션에 먼저 같은 값을 찍어, 같은 브라우저의 동시 요청이 끊기지 않게 한다.
     */
    public long revokeKeepingCurrent(long memberId, HttpSession current) {
        long epoch = clock.getAsLong();
        if (current != null) {
            try {
                current.setAttribute(SESSION_ATTRIBUTE, epoch);
            } catch (IllegalStateException e) {
                log.debug("[M] 현재 세션에 기준 시각을 찍지 못했습니다: {}", e.getMessage());
            }
        }
        store(memberId, epoch);
        return epoch;
    }

    /**
     * 트랜잭션 안에서 부르면 커밋된 뒤에 무효로 한다 (공통 규칙 8: DB 커밋 후 Redis 갱신). 롤백되면 아무것도 하지 않는다.
     * 트랜잭션이 없으면 바로 한다.
     */
    public void revokeAfterCommit(Long memberId) {
        if (memberId == null) {
            return;
        }
        long id = memberId;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    revoke(id);
                }
            });
        } else {
            revoke(id);
        }
    }

    /** 이 세션이 기준 시각보다 먼저 로그인한 세션이면 true. 기준 시각이 없거나 읽지 못하면 false */
    public boolean isRevoked(long memberId, HttpSession session) {
        long epoch = epochOf(memberId);
        if (epoch <= 0) {
            return false;
        }
        long loggedInAt = session.getCreationTime();
        if (session.getAttribute(SESSION_ATTRIBUTE) instanceof Long stamped) {
            loggedInAt = Math.max(loggedInAt, stamped);
        }
        return loggedInAt < epoch;
    }

    /** 기준 시각 (없으면 0). 서버 안에서 잠깐 기억한 값을 먼저 쓴다 */
    long epochOf(long memberId) {
        long now = clock.getAsLong();
        Cached cached = cache.get(memberId);
        if (cached != null && now - cached.loadedAt() < Policy.SESSION_EPOCH_LOCAL_CACHE_MILLIS) {
            return cached.epoch();
        }
        long epoch;
        try {
            String value = redis.opsForValue().get(key(memberId));
            epoch = value == null ? 0L : Long.parseLong(value);
        } catch (RuntimeException e) {
            warn("읽지", e);
            // 읽지 못하면 전에 알던 값(없으면 0)으로 판정하고, 캐시 시간 동안은 다시 읽지 않는다
            epoch = cached == null ? 0L : cached.epoch();
        }
        remember(memberId, epoch, now);
        return epoch;
    }

    private void store(long memberId, long epoch) {
        // 이 서버는 바로 반영한다
        remember(memberId, epoch, epoch);
        try {
            redis.opsForValue().set(key(memberId), Long.toString(epoch), TTL);
        } catch (RuntimeException e) {
            warn("적지", e);
        }
        // 요청마다 검사하는 필터로는 이미 열린 SSE 연결을 끊을 수 없어 이벤트로 알린다 (이 서버의 연결만)
        // TODO(확인 필요): 서버가 여러 대면 다른 서버에 붙은 SSE는 연결 유효 시간이 끝날 때까지 남는다
        if (events != null) {
            try {
                events.publishEvent(new MemberSessionsRevokedEvent(memberId));
            } catch (RuntimeException e) {
                log.warn("[M] 세션 무효화 이벤트를 처리하지 못했습니다 memberId={}: {}", memberId, e.toString());
            }
        }
    }

    private void remember(long memberId, long epoch, long loadedAt) {
        if (cache.size() >= Policy.SESSION_EPOCH_LOCAL_CACHE_MAX_ENTRIES && !cache.containsKey(memberId)) {
            // 크기 제한: 잠깐 쓰는 캐시라 통째로 비워도 Redis를 한 번 더 읽을 뿐이다
            cache.clear();
        }
        cache.put(memberId, new Cached(epoch, loadedAt));
    }

    /** Redis 장애 중에 요청마다 경고가 쌓이지 않게 캐시 시간에 한 번만 남긴다 */
    private void warn(String action, RuntimeException e) {
        long now = clock.getAsLong();
        if (now - lastWarnedAt >= Policy.SESSION_EPOCH_LOCAL_CACHE_MILLIS) {
            lastWarnedAt = now;
            log.warn("[M] 세션 기준 시각을 Redis에 {} 못했습니다. 이전 세션이 끊기지 않을 수 있습니다: {}", action, e.toString());
        }
    }
}
