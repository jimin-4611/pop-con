package com.popcon.lab.waitingroom.service;

import static com.popcon.lab.waitingroom.dto.PracticeQueueStatus.State.ADMITTED;
import static com.popcon.lab.waitingroom.dto.PracticeQueueStatus.State.IDLE;
import static com.popcon.lab.waitingroom.dto.PracticeQueueStatus.State.WAITING;
import static org.assertj.core.api.Assertions.assertThat;

import com.popcon.lab.waitingroom.repository.WaitingRoomPracticeRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

@EnabledIfEnvironmentVariable(named = "POPCON_REDIS_INTEGRATION", matches = "true")
@Timeout(25)
class WaitingRoomPracticeServiceTest {

    private static final long FIRST_MEMBER = 101L;
    private static final long SECOND_MEMBER = 205L;
    private final long scheduleId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
    private final String prefix = "study:spring:waiting-room:{" + scheduleId + "}";
    private LettuceConnectionFactory connectionFactory;
    private StringRedisTemplate redis;
    private WaitingRoomPracticeService service;

    @BeforeEach
    void connect() {
        connectionFactory = new LettuceConnectionFactory("127.0.0.1", 6379);
        connectionFactory.afterPropertiesSet();
        redis = new StringRedisTemplate(connectionFactory);
        service = new WaitingRoomPracticeService(new WaitingRoomPracticeRepository(redis));
    }

    @AfterEach
    void cleanUp() {
        try {
            if (redis != null) {
                redis.delete(List.of(prefix + ":queue", prefix + ":seq",
                        prefix + ":entry:" + FIRST_MEMBER, prefix + ":entry:" + SECOND_MEMBER));
            }
        } finally {
            connectionFactory.destroy();
        }
    }

    @Test
    void admitsInOrderAndChecksTheTokenAgainstTheMemberAndSchedule() {
        assertThat(service.status(scheduleId, FIRST_MEMBER).state()).isEqualTo(IDLE);
        assertThat(service.admitNext(scheduleId)).isEmpty();

        assertThat(service.join(scheduleId, FIRST_MEMBER).ahead()).isEqualTo(0L);
        assertThat(service.join(scheduleId, SECOND_MEMBER).ahead()).isEqualTo(1L);
        assertThat(service.join(scheduleId, FIRST_MEMBER).ahead()).isEqualTo(0L);

        assertThat(service.admitNext(scheduleId)).contains(FIRST_MEMBER);
        var admitted = service.status(scheduleId, FIRST_MEMBER);
        assertThat(admitted.state()).isEqualTo(ADMITTED);
        assertThat(admitted.remainingSeconds()).isBetween(1L, 600L);
        assertThat(service.hasAdmission(scheduleId, FIRST_MEMBER, admitted.admissionToken())).isTrue();
        assertThat(service.hasAdmission(scheduleId, SECOND_MEMBER, admitted.admissionToken())).isFalse();
        assertThat(service.hasAdmission(0, FIRST_MEMBER, admitted.admissionToken())).isFalse();
        assertThat(service.join(scheduleId, FIRST_MEMBER).admissionToken()).isEqualTo(admitted.admissionToken());

        assertThat(service.status(scheduleId, SECOND_MEMBER).ahead()).isEqualTo(0L);
        assertThat(service.admitNext(scheduleId)).contains(SECOND_MEMBER);
        assertThat(service.admitNext(scheduleId)).isEmpty();
    }

    @Test
    void concurrentRequestsCreateOneRegistrationAndIssueOneAdmission() throws Exception {
        var joins = race(() -> service.join(scheduleId, FIRST_MEMBER));
        assertThat(joins).allSatisfy(status -> {
            assertThat(status.state()).isEqualTo(WAITING);
            assertThat(status.ahead()).isEqualTo(0L);
        });
        assertThat(redis.opsForZSet().zCard(prefix + ":queue")).isEqualTo(1L);
        assertThat(redis.opsForValue().get(prefix + ":seq")).isEqualTo("1");

        var admissions = race(() -> service.admitNext(scheduleId));
        assertThat(admissions.stream().flatMap(Optional::stream).toList()).containsExactly(FIRST_MEMBER);
        assertThat(service.status(scheduleId, FIRST_MEMBER).state()).isEqualTo(ADMITTED);
    }

    private static <T> List<T> race(Callable<T> action) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<T>> pending = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                pending.add(executor.submit(() -> {
                    start.await();
                    return action.call();
                }));
            }
            start.countDown();

            List<T> results = new ArrayList<>();
            for (Future<T> result : pending) {
                results.add(result.get());
            }
            return results;
        }
    }
}
