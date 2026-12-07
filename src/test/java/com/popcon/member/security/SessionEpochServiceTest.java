package com.popcon.member.security;

import com.popcon.common.constant.Policy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-03][M-05][A-02] 세션 무효화 기준 시각: 기준 시각 전에 로그인한 세션만 끊고, Redis 장애 때는 끊지 않는다 */
class SessionEpochServiceTest {

    private static final long MEMBER = 7L;
    private static final String KEY = "popcon:member:7:session-epoch";

    private ValueOperations<String, String> values;
    private AtomicLong now;
    private SessionEpochService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        now = new AtomicLong(System.currentTimeMillis());
        service = new SessionEpochService(redis, now::get);
    }

    @AfterEach
    void clear() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void 기준_시각이_없으면_세션을_끊지_않는다() {
        when(values.get(KEY)).thenReturn(null);

        assertThat(service.isRevoked(MEMBER, new MockHttpSession())).isFalse();
    }

    @Test
    void 기준_시각보다_먼저_만든_세션은_끊는다() {
        MockHttpSession session = new MockHttpSession();
        when(values.get(KEY)).thenReturn(Long.toString(session.getCreationTime() + 1_000));

        assertThat(service.isRevoked(MEMBER, session)).isTrue();
    }

    @Test
    void 기준_시각_뒤에_로그인_시각을_찍은_세션은_유지한다() {
        // 로그인 전에 만들어진 세션(생성 시각은 오래됨)으로 기준 시각 뒤에 다시 로그인한 경우
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionEpochService.SESSION_ATTRIBUTE, session.getCreationTime() + 2_000);
        when(values.get(KEY)).thenReturn(Long.toString(session.getCreationTime() + 1_000));

        assertThat(service.isRevoked(MEMBER, session)).isFalse();
    }

    @Test
    void 비밀번호를_바꾼_브라우저의_세션만_남기고_나머지를_끊는다() {
        MockHttpSession current = new MockHttpSession();
        MockHttpSession other = new MockHttpSession();
        now.set(Math.max(current.getCreationTime(), other.getCreationTime()) + 5_000);

        long epoch = service.revokeKeepingCurrent(MEMBER, current);

        assertThat(epoch).isEqualTo(now.get());
        verify(values).set(KEY, Long.toString(epoch), Duration.ofMinutes(Policy.SESSION_EPOCH_TTL_MINUTES));
        assertThat(service.isRevoked(MEMBER, current)).isFalse();
        assertThat(service.isRevoked(MEMBER, other)).isTrue();
        // 무효로 한 서버는 Redis를 다시 읽지 않고 바로 반영한다
        verify(values, never()).get(anyString());
    }

    @Test
    void 탈퇴처럼_전부_끊으면_지금_세션도_끊긴다() {
        MockHttpSession session = new MockHttpSession();
        now.set(session.getCreationTime() + 5_000);

        service.revoke(MEMBER);

        assertThat(service.isRevoked(MEMBER, session)).isTrue();
    }

    @Test
    void Redis를_읽지_못하면_세션을_끊지_않는다() {
        when(values.get(KEY)).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(service.isRevoked(MEMBER, new MockHttpSession())).isFalse();
    }

    @Test
    void Redis에_적지_못해도_예외를_내지_않는다() {
        doThrow(new RedisConnectionFailureException("down")).when(values).set(anyString(), anyString(), any(Duration.class));

        service.revoke(MEMBER);
    }

    @Test
    void 기준_시각은_잠깐_기억해_요청마다_Redis를_읽지_않는다() {
        when(values.get(KEY)).thenReturn(null);
        MockHttpSession session = new MockHttpSession();

        service.isRevoked(MEMBER, session);
        service.isRevoked(MEMBER, session);
        verify(values, times(1)).get(KEY);

        now.addAndGet(Policy.SESSION_EPOCH_LOCAL_CACHE_MILLIS);
        service.isRevoked(MEMBER, session);
        verify(values, times(2)).get(KEY);
    }

    @Test
    void 다른_서버가_적은_기준_시각은_캐시_시간이_지나면_반영된다() {
        MockHttpSession session = new MockHttpSession();
        when(values.get(KEY)).thenReturn(null, Long.toString(session.getCreationTime() + 1_000));

        assertThat(service.isRevoked(MEMBER, session)).isFalse();
        now.addAndGet(Policy.SESSION_EPOCH_LOCAL_CACHE_MILLIS);
        assertThat(service.isRevoked(MEMBER, session)).isTrue();
    }

    @Test
    void 트랜잭션_안에서는_커밋된_뒤에만_무효로_한다() {
        TransactionSynchronizationManager.initSynchronization();

        service.revokeAfterCommit(MEMBER);
        verify(values, never()).set(anyString(), anyString(), any(Duration.class));

        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        assertThat(synchronizations).hasSize(1);
        synchronizations.get(0).afterCommit();
        verify(values).set(KEY, Long.toString(now.get()), Duration.ofMinutes(Policy.SESSION_EPOCH_TTL_MINUTES));
    }

    @Test
    void 트랜잭션이_없으면_바로_무효로_한다() {
        service.revokeAfterCommit(MEMBER);

        verify(values).set(KEY, Long.toString(now.get()), Duration.ofMinutes(Policy.SESSION_EPOCH_TTL_MINUTES));
    }

    @Test
    void 세션을_끊으면_열린_실시간_연결도_닫도록_알린다() {
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        service.setApplicationEventPublisher(events);

        service.revoke(MEMBER);
        service.revokeKeepingCurrent(MEMBER, new MockHttpSession());

        verify(events, times(2)).publishEvent(new MemberSessionsRevokedEvent(MEMBER));
    }
}
