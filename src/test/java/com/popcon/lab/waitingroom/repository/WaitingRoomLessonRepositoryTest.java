package com.popcon.lab.waitingroom.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/** [T-18] 실습 줄 넣기 Lua 스크립트. 로컬 Redis(127.0.0.1:6379)가 있을 때만 돈다 */
@EnabledIfEnvironmentVariable(named = "POPCON_REDIS_INTEGRATION", matches = "true")
@Timeout(25)
class WaitingRoomLessonRepositoryTest {

    private static final String FIRST = "load-test-1";
    private static final String SECOND = "load-test-2";
    private final long roomId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
    private LettuceConnectionFactory connectionFactory;
    private StringRedisTemplate redis;
    private WaitingRoomLessonRepository repository;

    @BeforeEach
    void connect() {
        connectionFactory = new LettuceConnectionFactory("127.0.0.1", 6379);
        connectionFactory.afterPropertiesSet();
        redis = new StringRedisTemplate(connectionFactory);
        repository = new WaitingRoomLessonRepository(redis);
    }

    @AfterEach
    void cleanUp() {
        try {
            String queue = WaitingRoomLessonRepository.queueKey(roomId);
            redis.delete(List.of(queue, queue + ":seq", WaitingRoomLessonRepository.entryKey(roomId, FIRST),
                    WaitingRoomLessonRepository.entryKey(roomId, SECOND)));
        } finally {
            connectionFactory.destroy();
        }
    }

    @Test
    void joinKeepsOrderAndIgnoresRepeatedJoins() {
        assertThat(repository.joinUnlessAdmitted(roomId, FIRST)).isTrue();
        assertThat(repository.joinUnlessAdmitted(roomId, SECOND)).isTrue();
        assertThat(repository.joinUnlessAdmitted(roomId, FIRST)).isFalse();

        assertThat(repository.rank(roomId, FIRST)).isZero();
        assertThat(repository.rank(roomId, SECOND)).isEqualTo(1L);
    }

    @Test
    void admittedMemberIsNotQueuedAgain() {
        assertThat(repository.joinUnlessAdmitted(roomId, FIRST)).isTrue();
        // 입장 허용(SET)과 줄에서 빼기(ZREM) 사이에 다시 눌러도 줄에 두 번 들어가지 않는다
        assertThat(repository.saveAdmission(roomId, FIRST, "token", Duration.ofMinutes(1))).isTrue();
        repository.remove(roomId, FIRST);

        assertThat(repository.joinUnlessAdmitted(roomId, FIRST)).isFalse();
        assertThat(repository.rank(roomId, FIRST)).isNull();
        assertThat(repository.hasAdmission(roomId, FIRST)).isTrue();
    }
}
