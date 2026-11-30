package com.popcon.stay.service;

import com.popcon.stay.mapper.StayReservationMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [B-04] 동시성 테스트 (AGENTS.md 4장): 재고 5실 객실에 동시 차감 100건 → 정확히 5건만 성공, sold_qty = 5.
 * 두 박 예약 100건을 동시에 보내도 박마다 따로 남거나 모자라지 않는다 (날짜 오름차순 차감 + 실패 시 전체 롤백).
 *
 * 실제 MySQL의 조건부 UPDATE 동작을 봐야 해서 DB 없이는 돌릴 수 없다. 이 PC에는 DB가 없고 공유 원격 DB에는 쓰면 안 되므로
 * 기본은 @Disabled. 로컬 docker DB(compose.loadtest.yaml 등, 04-extension-schema.sql 적용)가 있을 때 @Disabled를 지우고:
 *   MYSQL_HOST=127.0.0.1 MYSQL_PORT=3309 MYSQL_DATABASE=popcon_dev MYSQL_USER=popcon_dev MYSQL_PASSWORD=...
 *   ./gradlew test --tests '*StayInventoryConcurrency*'
 * 테스트용 숙소·객실·재고 행을 만들고 끝나면 지운다. 숙소 주인은 아무 회원 1명(member_id가 가장 작은 회원)을 쓴다.
 */
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true") // 로컬 DB에서만. 공유 원격 DB에서는 돌리지 않는다
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
})
@ActiveProfiles("local")
@Timeout(120)
class StayInventoryConcurrencyIntegrationTest {
    private static final int REQUESTS = 100;
    private static final int ROOMS = 5;

    @Autowired StayReservationMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;

    private Long stayId;
    private Long roomTypeId;

    @AfterEach
    void cleanUp() {
        if (roomTypeId != null) jdbc.update("DELETE FROM room_inventory WHERE room_type_id = ?", roomTypeId);
        if (roomTypeId != null) jdbc.update("DELETE FROM room_type WHERE room_type_id = ?", roomTypeId);
        if (stayId != null) jdbc.update("DELETE FROM stay WHERE stay_id = ?", stayId);
    }

    private void createRoom(LocalDate... days) {
        Long owner = jdbc.queryForObject("SELECT MIN(member_id) FROM member", Long.class);
        stayId = insert("INSERT INTO stay (owner_member_id, name, stay_type, address, status)"
                + " VALUES (" + owner + ", '동시성 테스트 숙소', 'HOTEL', '테스트', 'APPROVED')");
        roomTypeId = insert("INSERT INTO room_type (stay_id, name, capacity, base_price, room_count)"
                + " VALUES (" + stayId + ", '테스트 객실', 2, 10000, " + ROOMS + ")");
        for (LocalDate day : days) {
            jdbc.update("INSERT INTO room_inventory (room_type_id, stay_date, total_qty, price) VALUES (?, ?, ?, 10000)",
                    roomTypeId, day, ROOMS);
        }
    }

    private long insert(String sql) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    /** 여러 박을 날짜 오름차순으로 차감하고, 한 박이라도 0행이면 그 트랜잭션 전체를 롤백한다 (StayBookingService.reserve와 같은 순서) */
    private boolean book(List<LocalDate> days) {
        Boolean ok = transactions.execute(status -> {
            for (LocalDate day : days) {
                if (mapper.decreaseInventory(roomTypeId, day, 1) != 1) {
                    status.setRollbackOnly();
                    return false;
                }
            }
            return true;
        });
        return Boolean.TRUE.equals(ok);
    }

    private int runConcurrently(List<LocalDate> days) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                if (book(days)) success.incrementAndGet();
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) future.get();
        pool.shutdown();
        return success.get();
    }

    @Test
    void 한_박_재고_5실에_동시_차감_100건_중_5건만_성공한다() throws Exception {
        LocalDate day = LocalDate.now().plusDays(30);
        createRoom(day);

        int success = runConcurrently(List.of(day));

        assertThat(success).isEqualTo(ROOMS);
        assertThat(jdbc.queryForObject("SELECT sold_qty FROM room_inventory WHERE room_type_id = ? AND stay_date = ?",
                Integer.class, roomTypeId, day)).isEqualTo(ROOMS);
    }

    @Test
    void 두_박_예약을_동시에_100건_보내도_박마다_정확히_5실만_팔린다() throws Exception {
        LocalDate first = LocalDate.now().plusDays(40);
        createRoom(first, first.plusDays(1));

        int success = runConcurrently(List.of(first, first.plusDays(1)));

        assertThat(success).isEqualTo(ROOMS);
        assertThat(jdbc.queryForList("SELECT sold_qty FROM room_inventory WHERE room_type_id = ? ORDER BY stay_date",
                Integer.class, roomTypeId)).containsExactly(ROOMS, ROOMS);
    }
}
