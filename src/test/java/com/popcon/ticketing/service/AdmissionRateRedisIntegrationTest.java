package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.domain.ServerLoad;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper.Room;
import com.popcon.ticketing.repository.AdmissionRateRepository;
import com.popcon.ticketing.repository.AdmissionRateRepository.RateState;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * [T-18] 실제 Redis로 입장 속도 조절을 확인한다: 서버 여러 대의 보고를 모아 속도를 바꾸고,
 * 그 속도가 입장 스크립트의 배치 인원이 되며, 조절은 한 대만 맡는다.
 * 테스트 전용 Redis DB(15번)를 비우고 쓴다. 실행: POPCON_DB_INTEGRATION=true SPRING_DATA_REDIS_HOST=... ./gradlew test
 */
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
class AdmissionRateRedisIntegrationTest {
    private static final long TICKETING = 990_001L;
    private static final long TTL = Duration.ofMinutes(Policy.WAITING_ROOM_ADMISSION_MINUTES).toMillis();
    private static final long HEARTBEAT = Duration.ofSeconds(Policy.WAITING_ROOM_HEARTBEAT_TIMEOUT_SECONDS).toMillis();

    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private AdmissionRateRepository rates;
    private TicketingWaitingRoomRepository rooms;
    private TicketingWaitingRoomMapper mapper;
    private AdmissionRateService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        var config = new RedisStandaloneConfiguration(
                System.getenv().getOrDefault("SPRING_DATA_REDIS_HOST", "127.0.0.1"),
                Integer.parseInt(System.getenv().getOrDefault("SPRING_DATA_REDIS_PORT", "6379")));
        config.setDatabase(15);
        factory = new LettuceConnectionFactory(config);
        factory.afterPropertiesSet();
        factory.start();
        redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
        redis.execute((org.springframework.data.redis.core.RedisCallback<Object>) c -> { c.serverCommands().flushDb(); return null; });
        rates = new AdmissionRateRepository(redis);
        rooms = new TicketingWaitingRoomRepository(redis);
        mapper = mock(TicketingWaitingRoomMapper.class);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        when(mapper.findOpenRooms(any())).thenReturn(List.of(new Room(TICKETING, now.minusHours(1), now.plusHours(1), 99L)));
        service = new AdmissionRateService(new ServerLoadMonitor(mock(ObjectProvider.class)), rates, rooms, mapper, 0);
    }

    @AfterEach
    void tearDown() {
        redis.execute((org.springframework.data.redis.core.RedisCallback<Object>) c -> { c.serverCommands().flushDb(); return null; });
        factory.destroy();
    }

    private long queue(int members, long now) {
        long closesAt = now + Duration.ofHours(1).toMillis();
        for (long m = 1; m <= members; m++) rooms.status(TICKETING, m, now, true, closesAt, TTL, HEARTBEAT);
        rooms.rememberRoom(TICKETING, closesAt);
        return closesAt;
    }

    private void report(String id, long p95, long now) {
        rates.publish(new ServerLoad(id, 500, p95, 3, 5, 10, 0, 0.3, now), Duration.ofSeconds(5));
    }

    @Test
    void healthyReportsRaiseTheRateAndHalfOrMoreOverloadedServersHalveIt() {
        long now = System.currentTimeMillis();
        queue(100, now);
        report("spring-a", 100, now);
        report("spring-b", 150, now);
        report("spring-c", 120, now);

        RateState raised = service.adjust(now);
        assertThat(raised.rate()).isEqualTo(Policy.ADMISSION_RATE_START + Policy.ADMISSION_RATE_STEP);
        assertThat(raised.rooms()).isEqualTo(1);
        assertThat(raised.verdict()).isEqualTo("HEALTHY");

        for (int i = 0; i < 5; i++) service.adjust(now);
        int beforeOverload = rates.rate().rate();
        report("spring-b", 2_000, now);

        // 세 대 중 한 대만 느리면 낮추지 않고 그대로 둔다 (더 올리지도 않는다)
        RateState held = service.adjust(now);
        assertThat(held.rate()).isEqualTo(beforeOverload);
        assertThat(held.verdict()).isEqualTo("BUSY");

        // 절반 이상(세 대 중 두 대)이 느리면 절반으로 낮춘다
        report("spring-c", 2_000, now);
        RateState lowered = service.adjust(now);
        assertThat(lowered.rate()).isEqualTo((int) Math.floor(beforeOverload * Policy.ADMISSION_RATE_DECREASE));
        assertThat(lowered.verdict()).isEqualTo("OVERLOADED");
        assertThat(lowered.reason()).contains("spring-b");
        assertThat(service.pace().batch()).isEqualTo(lowered.rate());
    }

    @Test
    void reportsFromStoppedServersAreIgnored() {
        long now = System.currentTimeMillis();
        queue(10, now);
        report("old", 3_000, now - 10_000);
        report("live", 100, now);

        assertThat(rates.recentLoads(now, Duration.ofSeconds(5))).extracting(ServerLoad::instanceId).containsExactly("live");
        assertThat(service.adjust(now).verdict()).isEqualTo("HEALTHY");
    }

    @Test
    void fixedRateIgnoresOverloadAndSwitchingBackRestartsTheAdaptiveRate() {
        long now = System.currentTimeMillis();
        queue(100, now);
        report("spring-a", 2_000, now);
        var fixed = new AdmissionRateService(mock(ServerLoadMonitor.class), rates, rooms, mapper, 10);

        assertThat(fixed.pace().batch()).isEqualTo(10);
        assertThat(fixed.adjust(now).verdict()).isEqualTo("FIXED");
        assertThat(fixed.status().rate()).isEqualTo(10);

        assertThat(service.effectiveRate()).isEqualTo(Policy.ADMISSION_RATE_START);
        assertThat(service.adjust(now).rate()).isEqualTo(2);
    }

    @Test
    void theAdmitScriptLetsInTheChosenBatchAfterTheInitialGroup() {
        long now = System.currentTimeMillis();
        long closesAt = queue(200, now);

        rooms.admit(TICKETING, now, Policy.WAITING_ROOM_INITIAL_ADMISSION, 30, Policy.WAITING_ROOM_ADMIT_INTERVAL_MILLIS,
                TTL, HEARTBEAT, closesAt);
        rooms.admit(TICKETING, now + 10, Policy.WAITING_ROOM_INITIAL_ADMISSION, 30, Policy.WAITING_ROOM_ADMIT_INTERVAL_MILLIS,
                TTL, HEARTBEAT, closesAt);
        assertThat(rooms.waitingCount(TICKETING)).as("간격 전에는 다음 배치가 없다").isEqualTo(150);

        rooms.admit(TICKETING, now + Policy.WAITING_ROOM_ADMIT_INTERVAL_MILLIS, Policy.WAITING_ROOM_INITIAL_ADMISSION, 30,
                Policy.WAITING_ROOM_ADMIT_INTERVAL_MILLIS, TTL, HEARTBEAT, closesAt);
        assertThat(rooms.waitingCount(TICKETING)).isEqualTo(120);
        assertThat(rooms.isAdmitted(TICKETING, 80, now + 2_000)).isTrue();
        assertThat(rooms.isAdmitted(TICKETING, 81, now + 2_000)).isFalse();
    }

    @Test
    void restoredQueueKeepsItsOrderAndPausesAdmissionUntilTheGraceEnds() {
        long joinedAt = System.currentTimeMillis();
        long closesAt = queue(3, joinedAt);
        long recoveredAt = joinedAt + HEARTBEAT * 2;
        long grace = Duration.ofSeconds(Policy.WAITING_ROOM_RECOVERY_GRACE_SECONDS).toMillis();
        String stateKey = "popcon:ticketing:{" + TICKETING + "}:waiting-room:state";
        redis.opsForHash().put(stateKey, "redisRunId", "previous-redis-process");

        rooms.admit(TICKETING, recoveredAt, 2, 2, 1_000, TTL, HEARTBEAT, closesAt);
        assertThat(rooms.waitingCount(TICKETING)).isEqualTo(3);
        assertThat(rooms.status(TICKETING, 1, recoveredAt, false, 0, TTL, HEARTBEAT).recoveryUntil())
                .isEqualTo(recoveredAt + grace);

        long beforeDeadline = recoveredAt + grace - 1;
        assertThat(rooms.status(TICKETING, 1, beforeDeadline, false, 0, TTL, HEARTBEAT).rank()).isZero();
        assertThat(rooms.status(TICKETING, 3, beforeDeadline, false, 0, TTL, HEARTBEAT).rank()).isEqualTo(2);

        rooms.admit(TICKETING, beforeDeadline + 1, 2, 2, 1_000, TTL, HEARTBEAT, closesAt);
        assertThat(rooms.isAdmitted(TICKETING, 1, beforeDeadline + 1)).isTrue();
        assertThat(rooms.isAdmitted(TICKETING, 2, beforeDeadline + 1)).isFalse();
        assertThat(rooms.isAdmitted(TICKETING, 3, beforeDeadline + 1)).isTrue();
        assertThat(rooms.waitingCount(TICKETING)).isZero();
    }

    @Test
    void theFirstMemberAfterARedisRestartIsNotHeldAsARestoredQueue() {
        long now = System.currentTimeMillis();
        long closesAt = now + Duration.ofHours(1).toMillis();
        String stateKey = "popcon:ticketing:{" + TICKETING + "}:waiting-room:state";
        redis.opsForHash().put(stateKey, "redisRunId", "previous-redis-process");
        redis.opsForHash().put(stateKey, "closesAt", Long.toString(closesAt));

        assertThat(rooms.status(TICKETING, 1, now, true, closesAt, TTL, HEARTBEAT).recoveryUntil()).isZero();
        rooms.admit(TICKETING, now, Policy.WAITING_ROOM_INITIAL_ADMISSION, 4, 1_000, TTL, HEARTBEAT, closesAt);

        assertThat(rooms.isAdmitted(TICKETING, 1, now)).isTrue();
    }

    @Test
    void aSecondServerDoesNotAdjustBeforeTheControlIntervalEvenAfterTheLockExpires() {
        long now = System.currentTimeMillis();
        queue(10, now);
        report("spring-a", 100, now);

        assertThat(service.control(now)).isTrue();
        int rate = rates.rate().rate();
        redis.delete("popcon:ticketing:waiting-room:admission-rate:lock");

        assertThat(service.control(now + Policy.ADMISSION_CONTROL_INTERVAL_MILLIS - 200)).isFalse();
        assertThat(rates.rate().rate()).isEqualTo(rate);
        assertThat(service.control(now + Policy.ADMISSION_CONTROL_INTERVAL_MILLIS)).isTrue();
    }

    @Test
    void onlyOneServerLeadsEachControlPeriod() {
        Duration hold = Duration.ofMillis(Policy.ADMISSION_CONTROL_INTERVAL_MILLIS - 200);

        assertThat(rates.tryLead("spring-a", hold)).isTrue();
        assertThat(rates.tryLead("spring-b", hold)).isFalse();
        assertThat(rates.tryLead("spring-c", hold)).isFalse();
    }
}
