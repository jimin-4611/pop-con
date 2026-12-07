package com.popcon.ticketing.service;

import com.popcon.ticketing.dto.TicketingEditDtos.UpdateRequest;
import com.popcon.ticketing.dto.TicketingRegistrationRequest;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Category;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Facility;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Round;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Seat;
import com.popcon.ticketing.service.TicketingRegistrationService.EditRejected;
import com.popcon.ticketing.service.TicketingRegistrationService.EditRejection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [P-03] 동시성 테스트: 같은 배치도 version으로 동시에 두 번 저장하면 정확히 하나만 성공하고,
 * 남은 좌석은 이긴 요청의 좌석 그대로다 (seat_layout.version 낙관적 락, AGENTS.md 4장 ③).
 * 실제 MySQL 행 잠금을 봐야 해서 DB가 있을 때만 돈다 (SeatHoldConcurrencyIntegrationTest와 같은 환경변수).
 * 테스트용 티켓팅을 직접 등록하고 끝나면 지운다.
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
})
@ActiveProfiles({"local", "cluster"})
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Timeout(60)
class TicketingEditConcurrencyIntegrationTest {
    @Autowired TicketingRegistrationService service;
    @Autowired TicketingReviewService review;
    @Autowired JdbcTemplate jdbc;

    private Long eventId;

    @AfterEach
    void cleanUp() {
        if (eventId == null) return;
        Map<String, Object> ids = jdbc.queryForMap("SELECT layout_id, venue_id FROM event WHERE event_id = ?", eventId);
        jdbc.update("DELETE FROM event_schedule WHERE event_id = ?", eventId);
        jdbc.update("DELETE FROM ticketing WHERE event_id = ?", eventId);
        jdbc.update("DELETE FROM event WHERE event_id = ?", eventId);
        jdbc.update("DELETE FROM layout_seat WHERE layout_id = ?", ids.get("layout_id"));
        jdbc.update("DELETE FROM layout_object WHERE layout_id = ?", ids.get("layout_id"));
        jdbc.update("DELETE FROM seat_layout WHERE layout_id = ?", ids.get("layout_id"));
        jdbc.update("DELETE FROM venue WHERE venue_id = ?", ids.get("venue_id"));
    }

    private static TicketingRegistrationRequest request(String title, int seatCount) {
        List<Seat> seats = IntStream.rangeClosed(1, seatCount)
                .mapToObj(n -> new Seat("R석 1열 " + n + "번", n, 2, 50000)).toList();
        return new TicketingRegistrationRequest(title, Category.PERFORMANCE, "동시 수정 테스트", null, "테스트 공연장",
                "서울시 테스트로 1", LocalDate.of(2027, 1, 10), LocalDate.of(2027, 1, 11),
                LocalDateTime.of(2027, 1, 1, 20, 0), LocalDateTime.of(2027, 1, 9, 20, 0), 2, 10, 3,
                seats, List.of(new Facility("무대", "STAGE", 1, 1, 10, 1)), "{\"seats\":" + seatCount + "}",
                List.of(new Round(LocalDate.of(2027, 1, 10), LocalTime.of(19, 0), LocalTime.of(21, 0))));
    }

    /** [P] BBE-3: 관리자가 목록에서 본 뒤 관계자가 고쳤으면, 본 version으로 승인해도 409이고 공개되지 않는다 */
    @Test
    void 심사_중에_고친_내용은_예전_version으로_승인할_수_없다() {
        long organizer = organizer();
        Long admin = jdbc.query("SELECT member_id FROM member WHERE role = 'ROLE_ADMIN' AND status = 'ACTIVE'"
                + " ORDER BY member_id LIMIT 1", rs -> rs.next() ? rs.getLong(1) : null);
        assertThat(admin).isNotNull();
        var registered = service.register(organizer, request("BBE-3 심사 중 수정", 3));
        eventId = registered.eventId();
        int seen = 0;

        service.update(organizer, registered.ticketingId(), new UpdateRequest(seen, request("BBE-3 심사 중 바꾼 제목", 3)));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> review.approve(admin, eventId, seen))
                .isInstanceOfSatisfying(com.popcon.member.service.AdminActionException.class,
                        e -> assertThat(e.getStatus().value()).isEqualTo(409));
        assertThat(jdbc.queryForObject("SELECT status FROM event WHERE event_id = ?", String.class, eventId))
                .isEqualTo("PENDING");
        review.approve(admin, eventId, seen + 1);
        assertThat(jdbc.queryForObject("SELECT status FROM event WHERE event_id = ?", String.class, eventId))
                .isEqualTo("APPROVED");
    }

    private long organizer() {
        return jdbc.queryForObject("SELECT m.member_id FROM member m"
                + " JOIN member_partner_type p ON p.member_id = m.member_id"
                + " WHERE m.role = 'ROLE_PARTNER' AND m.status = 'ACTIVE' AND p.partner_type = 'ORGANIZER'"
                + " ORDER BY m.member_id LIMIT 1", Long.class);
    }

    @Test
    void 같은_버전으로_동시에_두_번_저장하면_하나만_성공한다() throws Exception {
        Long organizer = jdbc.query("SELECT m.member_id FROM member m"
                        + " JOIN member_partner_type p ON p.member_id = m.member_id"
                        + " WHERE m.role = 'ROLE_PARTNER' AND m.status = 'ACTIVE' AND p.partner_type = 'ORGANIZER'"
                        + " ORDER BY m.member_id LIMIT 1",
                rs -> rs.next() ? rs.getLong(1) : null);
        assertThat(organizer).as("승인된 주최사 회원이 있어야 한다 (02-demo.sql)").isNotNull();
        var registered = service.register(organizer, request("P-03 동시 수정 테스트", 3));
        eventId = registered.eventId();

        // 두 요청은 좌석 수가 달라서, 남은 좌석 수로 어느 쪽이 이겼는지와 섞이지 않았는지를 본다
        List<Integer> seatCounts = List.of(4, 6);
        CountDownLatch ready = new CountDownLatch(seatCounts.size());
        CountDownLatch start = new CountDownLatch(1);
        Map<Integer, Object> outcomes = new ConcurrentHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(seatCounts.size());
        List<Future<?>> futures = new ArrayList<>();
        for (int seatCount : seatCounts) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    service.update(organizer, registered.ticketingId(),
                            new UpdateRequest(0, request("P-03 동시 수정 " + seatCount, seatCount)));
                    outcomes.put(seatCount, "OK");
                } catch (EditRejected e) {
                    outcomes.put(seatCount, e.rejection());
                }
                return null;
            }));
        }
        ready.await();
        start.countDown();
        for (Future<?> future : futures) future.get();
        pool.shutdown();

        assertThat(outcomes.values()).containsExactlyInAnyOrder("OK", EditRejection.VERSION_CONFLICT);
        int winner = outcomes.entrySet().stream().filter(e -> "OK".equals(e.getValue())).findFirst().orElseThrow().getKey();
        Map<String, Object> saved = jdbc.queryForMap("SELECT l.version, l.editor_draft, e.status, e.title,"
                + " (SELECT COUNT(*) FROM layout_seat s WHERE s.layout_id = l.layout_id) AS seat_count"
                + " FROM event e JOIN seat_layout l ON l.layout_id = e.layout_id WHERE e.event_id = ?", eventId);
        assertThat(((Number) saved.get("version")).intValue()).isEqualTo(1);
        assertThat(((Number) saved.get("seat_count")).intValue()).isEqualTo(winner);
        assertThat(saved.get("title")).isEqualTo("P-03 동시 수정 " + winner);
        assertThat(saved.get("status")).isEqualTo("PENDING");
        assertThat(String.valueOf(saved.get("editor_draft")).replace(" ", "")).isEqualTo("{\"seats\":" + winner + "}");

        var view = service.detail(organizer, registered.ticketingId());
        assertThat(view.version()).isEqualTo(1);
        assertThat(view.status()).isEqualTo("PENDING");
        assertThat(view.editable()).isTrue();
        assertThat(view.layout().seats()).hasSize(winner).first().isEqualTo(new Seat("R석 1열 1번", 1, 2, 50000));
        assertThat(view.layout().facilities()).containsExactly(new Facility("무대", "STAGE", 1, 1, 10, 1));
    }
}
