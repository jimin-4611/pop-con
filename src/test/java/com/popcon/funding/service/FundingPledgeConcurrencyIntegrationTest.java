package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.funding.dto.FundingDtos.PledgeRequest;
import com.popcon.ticketing.repository.BookingGuardRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * [F] 동시성 테스트 (AGENTS.md 4장): 동시 후원 요청 100건 중 정확히 재고만큼만 성공해야 한다.
 * 실제 MySQL의 조건부 UPDATE·행 잠금을 봐야 해서 펀딩 테이블(04-extension-schema.sql)이 있는 로컬 DB로만 돌린다.
 * 공유 원격 DB(.env)에는 절대 돌리지 않는다 (회원·펀딩 행을 만들고 지운다).
 * 실행 (compose.team-dev.yaml 의 빈 볼륨 MySQL처럼 01~04가 들어간 DB):
 *   POPCON_FUNDING_DB_INTEGRATION=true MYSQL_HOST=127.0.0.1 MYSQL_PORT=3306 MYSQL_DATABASE=popcon_dev
 *   MYSQL_USER=popcon_dev MYSQL_PASSWORD=popcon-dev-db ./gradlew test --tests '*FundingPledgeConcurrency*'
 */
@SpringBootTest(properties = {
        "popcon.funding.scheduler-enabled=false",
        "popcon.email-verification.enabled=false",
})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "POPCON_FUNDING_DB_INTEGRATION", matches = "true")
@Timeout(180)
class FundingPledgeConcurrencyIntegrationTest {
    private static final int REQUESTS = 100;

    @Autowired FundingPledgeService service;
    @Autowired JdbcTemplate jdbc;
    /** 요청 빈도 제한(Redis)은 단위 테스트에서 본다. 여기서는 DB 잠금·조건부 UPDATE만 본다 */
    @MockitoBean BookingGuardRepository bookingGuard;

    private final String tag = "ft" + Long.toString(System.nanoTime(), 36).substring(0, 6);
    private final List<Long> fundingIds = new ArrayList<>();

    @BeforeEach
    void allowHoldRate() {
        when(bookingGuard.tryAcquireHoldRate(anyLong(), anyLong())).thenReturn(true);
    }

    @AfterEach
    void cleanUp() {
        for (long fundingId : fundingIds) {
            jdbc.update("DELETE FROM funding_pledge WHERE funding_id = ?", fundingId);
            jdbc.update("DELETE FROM funding_bus WHERE funding_id = ?", fundingId);
            jdbc.update("DELETE FROM funding_reward WHERE funding_id = ?", fundingId);
            jdbc.update("DELETE FROM funding WHERE funding_id = ?", fundingId);
        }
        jdbc.update("DELETE FROM member WHERE login_id LIKE ?", tag + "%");
    }

    @Test
    void 남은_리워드_10개에_동시_후원_100건이면_정확히_10건만_성공한다() throws Exception {
        long creator = member("c");
        long fundingId = funding(creator, "GOODS");
        long rewardId = reward(fundingId, 10, 4);
        List<Long> members = members(REQUESTS);

        Result result = race(REQUESTS, i -> service.pledge(members.get(i), fundingId, new PledgeRequest(rewardId, null, 1)));

        assertThat(result.success()).isEqualTo(10);
        assertThat(result.soldOut()).isEqualTo(REQUESTS - 10);
        assertThat(soldQty(rewardId)).isEqualTo(10);
        assertThat(count("SELECT COUNT(*) FROM funding_pledge WHERE funding_id = ? AND status = 'PENDING'", fundingId))
                .isEqualTo(10);
    }

    @Test
    void 버스_좌석_5석에_동시_후원_100건이면_5건만_성공하고_실패한_리워드_수량은_돌아온다() throws Exception {
        long creator = member("c");
        long fundingId = funding(creator, "BUS");
        long rewardId = reward(fundingId, 1000, 4);
        long busId = insert("INSERT INTO funding_bus (funding_id, route_name, departure_place, departure_at,"
                + " total_seats, min_passengers) VALUES (?, '테스트 1호차', '테스트역', ?, 5, 1)", fundingId, now().plusDays(3));
        List<Long> members = members(REQUESTS);

        Result result = race(REQUESTS, i -> service.pledge(members.get(i), fundingId, new PledgeRequest(rewardId, busId, 1)));

        assertThat(result.success()).isEqualTo(5);
        assertThat(count("SELECT sold_seats FROM funding_bus WHERE bus_id = ?", busId)).isEqualTo(5);
        // 버스 좌석이 모자라 실패한 요청의 리워드 차감은 같은 트랜잭션이라 롤백됐다
        assertThat(soldQty(rewardId)).isEqualTo(5);
    }

    @Test
    void 한_회원이_동시에_20번_눌러도_결제_대기_한도만큼만_잡힌다() throws Exception {
        long creator = member("c");
        long fundingId = funding(creator, "GOODS");
        long rewardId = reward(fundingId, 100, 4);
        long member = member("u");

        Result result = race(20, i -> service.pledge(member, fundingId, new PledgeRequest(rewardId, null, 1)));

        // 회원 행 잠금으로 줄을 서서 결제 대기 후원 수 상한이 정확히 지켜진다
        assertThat(result.success()).isEqualTo(Policy.FUNDING_MAX_PENDING_PER_MEMBER);
        assertThat(soldQty(rewardId)).isEqualTo(Policy.FUNDING_MAX_PENDING_PER_MEMBER);
    }

    @Test
    void 한_회원이_동시에_20번_눌러도_1인_한도_4개까지만_잡힌다() throws Exception {
        long creator = member("c");
        long fundingId = funding(creator, "GOODS");
        long rewardId = reward(fundingId, 100, 4);
        long member = member("u");

        Result result = race(20, i -> service.pledge(member, fundingId, new PledgeRequest(rewardId, null, 3)));

        assertThat(result.success()).isEqualTo(1);
        assertThat(soldQty(rewardId)).isEqualTo(3);
    }

    // ---------- 준비 ----------

    private record Result(int success, int soldOut) {}

    private interface Attempt {
        void run(int index);
    }

    private Result race(int requests, Attempt attempt) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger soldOut = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            int index = i;
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    attempt.run(index);
                    success.incrementAndGet();
                } catch (FundingException e) {
                    // 재고 부족·1인 한도 초과만 정상 실패로 센다 (그 밖의 예외는 테스트 실패)
                    if (e.getStatus() != HttpStatus.CONFLICT) throw e;
                    soldOut.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) future.get();
        pool.shutdown();
        return new Result(success.get(), soldOut.get());
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE).withNano(0);
    }

    private long member(String kind) {
        String login = tag + kind + Long.toString(System.nanoTime() % 100000, 36);
        return insert("INSERT INTO member (login_id, nickname, email, email_verified, role, status)"
                + " VALUES (?, ?, ?, 1, ?, 'ACTIVE')", login, login, login + "@popcon.invalid",
                "c".equals(kind) ? "ROLE_PARTNER" : "ROLE_USER");
    }

    private List<Long> members(int count) {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String login = tag + "m" + i;
            ids.add(insert("INSERT INTO member (login_id, nickname, email, email_verified, role, status)"
                    + " VALUES (?, ?, ?, 1, 'ROLE_USER', 'ACTIVE')", login, login, login + "@popcon.invalid"));
        }
        return ids;
    }

    private long funding(long creator, String type) {
        long id = insert("INSERT INTO funding (type_code, creator_member_id, title, goal_amount, starts_at, ends_at,"
                + " status) VALUES (?, ?, '동시성 테스트 펀딩', 100000, ?, ?, 'OPEN')", type, creator,
                now().minusHours(1), now().plusDays(1));
        fundingIds.add(id);
        return id;
    }

    private long reward(long fundingId, int totalQty, int maxPerMember) {
        return insert("INSERT INTO funding_reward (funding_id, name, price, total_qty, max_per_member)"
                + " VALUES (?, '테스트 리워드', 1000, ?, ?)", fundingId, totalQty, maxPerMember);
    }

    /** INSERT 후 AUTO_INCREMENT 키 (같은 연결에서 받는다) */
    private long insert(String sql, Object... args) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    private int soldQty(long rewardId) {
        return count("SELECT sold_qty FROM funding_reward WHERE reward_id = ?", rewardId);
    }

    private int count(String sql, long id) {
        Integer value = jdbc.queryForObject(sql, Integer.class, id);
        return value == null ? 0 : value;
    }
}
