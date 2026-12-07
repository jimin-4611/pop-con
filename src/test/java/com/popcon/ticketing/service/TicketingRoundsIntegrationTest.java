package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.event.dto.EventCard;
import com.popcon.event.mapper.EventMapper;
import com.popcon.event.mapper.WishlistMapper;
import com.popcon.event.service.EventScheduleService;
import com.popcon.recommend.mapper.RecommendationMapper;
import com.popcon.review.service.ReportService;
import com.popcon.search.dto.EventIndexRow;
import com.popcon.search.mapper.SearchEventMapper;
import com.popcon.ticketing.dto.AfterSaleDtos.CheckinResult;
import com.popcon.ticketing.dto.TicketingEditDtos.UpdateRequest;
import com.popcon.ticketing.dto.TicketingRegistrationRequest;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Category;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Facility;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Round;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Seat;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.service.TicketingRegistrationService.EditRejected;
import com.popcon.ticketing.service.TicketingRegistrationService.EditRejection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [P][T] 회차별 판매 통합 테스트. 회차마다 숨은 행사·티켓팅·배치도가 따로라, 선점·매수 제한·대기열·검표가
 * 회차 단위로 갈리는지와 회차 묶음 수정·승인·숨김·공개 범위를 실제 MySQL로 확인한다.
 * 로컬 DB에서만 돈다 (SeatHoldConcurrencyIntegrationTest와 같은 환경변수). 만든 행사 묶음은 끝나면 지운다.
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
})
@ActiveProfiles({"local", "cluster"})
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Timeout(180)
class TicketingRoundsIntegrationTest {
    private static final int REQUESTS = 100;
    private static final String FIRST_SEAT = "R석 1열 1번";

    @Autowired TicketingRegistrationService registration;
    @Autowired TicketingReviewService review;
    @Autowired TicketingListingService listing;
    @Autowired SeatHoldWriter writer;
    @Autowired SeatReturnService seatReturn;
    @Autowired TicketCheckService checks;
    @Autowired ReportService reports;
    @Autowired EventScheduleService schedules;
    @Autowired TicketingBookingMapper bookingMapper;
    @Autowired EventMapper eventMapper;
    @Autowired WishlistMapper wishlistMapper;
    @Autowired RecommendationMapper recommendationMapper;
    @Autowired SearchEventMapper searchMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    private long organizer;
    private long admin;
    private final List<Long> heads = new ArrayList<>();

    /** 회차 하나 = 그 회차의 티켓팅·행사·배치도 */
    private record RoundIds(int roundNo, long ticketingId, long eventId, long layoutId) {}

    @BeforeEach
    void members() {
        organizer = jdbc.queryForObject("SELECT m.member_id FROM member m"
                + " JOIN member_partner_type p ON p.member_id = m.member_id"
                + " WHERE m.role = 'ROLE_PARTNER' AND m.status = 'ACTIVE' AND p.partner_type = 'ORGANIZER'"
                + " ORDER BY m.member_id LIMIT 1", Long.class);
        admin = jdbc.queryForObject("SELECT member_id FROM member WHERE role = 'ROLE_ADMIN' AND status = 'ACTIVE'"
                + " ORDER BY member_id LIMIT 1", Long.class);
    }

    @AfterEach
    void cleanUp() {
        for (long head : heads) {
            List<Map<String, Object>> group = jdbc.queryForList("SELECT event_id, layout_id, venue_id FROM event"
                    + " WHERE event_id = ? OR parent_event_id = ? ORDER BY parent_event_id IS NULL, event_id", head, head);
            for (Map<String, Object> event : group) {
                Object eventId = event.get("event_id");
                jdbc.update("DELETE FROM waitlist_offer WHERE event_id = ?", eventId);
                jdbc.update("DELETE g FROM waitlist_grade g JOIN waitlist w ON w.waitlist_id = g.waitlist_id"
                        + " WHERE w.event_id = ?", eventId);
                jdbc.update("DELETE FROM waitlist WHERE event_id = ?", eventId);
                jdbc.update("DELETE FROM ticket WHERE event_id = ?", eventId);
                jdbc.update("DELETE FROM reservation_item WHERE event_id = ?", eventId);
                jdbc.update("DELETE FROM reservation WHERE event_id = ?", eventId);
                jdbc.update("DELETE FROM wishlist WHERE event_id = ?", eventId);
            }
            jdbc.update("DELETE FROM report WHERE target_type = 'EVENT' AND target_id = ?", head);
            jdbc.update("DELETE FROM event_schedule WHERE event_id = ?", head);
            for (Map<String, Object> event : group) {
                jdbc.update("DELETE FROM ticketing WHERE event_id = ?", event.get("event_id"));
                jdbc.update("DELETE FROM event WHERE event_id = ?", event.get("event_id"));
            }
            for (Map<String, Object> event : group) {
                jdbc.update("DELETE FROM layout_seat WHERE layout_id = ?", event.get("layout_id"));
                jdbc.update("DELETE FROM layout_object WHERE layout_id = ?", event.get("layout_id"));
                jdbc.update("DELETE FROM seat_layout WHERE layout_id = ?", event.get("layout_id"));
            }
            jdbc.update("DELETE FROM venue WHERE venue_id = ?", group.get(group.size() - 1).get("venue_id"));
        }
    }

    // ---- 준비 ----

    private static TicketingRegistrationRequest request(String title, int seatCount, int maxPerMember, int roundCount) {
        LocalDate first = LocalDate.now(Policy.ZONE).plusDays(5);
        List<Seat> seats = IntStream.rangeClosed(1, seatCount)
                .mapToObj(n -> new Seat("R석 1열 " + n + "번", n, 2, 50000)).toList();
        // 일부러 늦은 회차부터 보낸다: 서버가 시작 순으로 회차 번호를 매긴다
        List<Round> rounds = IntStream.range(0, roundCount).map(i -> roundCount - 1 - i)
                .mapToObj(i -> new Round(first.plusDays(i), LocalTime.of(19, 0), LocalTime.of(21, 0))).toList();
        return new TicketingRegistrationRequest(title, Category.PERFORMANCE, "회차 테스트", null, "회차 공연장",
                "서울시 회차로 1", first, first.plusDays(roundCount),
                LocalDateTime.now(Policy.ZONE).minusHours(1).truncatedTo(ChronoUnit.MINUTES),
                LocalDateTime.of(first.plusDays(30), LocalTime.of(23, 0)), maxPerMember, seatCount, 3,
                seats, List.of(new Facility("무대", "STAGE", 1, 1, seatCount, 1)), "{\"rounds\":" + roundCount + "}",
                rounds);
    }

    private long register(TicketingRegistrationRequest request) {
        var result = registration.register(organizer, request);
        heads.add(result.eventId());
        return result.eventId();
    }

    private long registerApproved(int seatCount, int maxPerMember, int roundCount) {
        long head = register(request("회차 판매 테스트", seatCount, maxPerMember, roundCount));
        review.approve(admin, head, jdbc.queryForObject("SELECT l.version FROM seat_layout l JOIN event e ON e.layout_id = l.layout_id"
                + " WHERE e.event_id = ?", Integer.class, head));
        return head;
    }

    private List<RoundIds> rounds(long head) {
        return jdbc.query("SELECT s.round_no, t.ticketing_id, t.event_id, t.seat_layout_id FROM event_schedule s"
                        + " JOIN ticketing t ON t.ticketing_id = s.ticketing_id WHERE s.event_id = ? ORDER BY s.round_no",
                (rs, i) -> new RoundIds(rs.getInt(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)), head);
    }

    private long seat(RoundIds round, String name) {
        return jdbc.queryForObject("SELECT seat_id FROM layout_seat WHERE layout_id = ? AND name = ?",
                Long.class, round.layoutId(), name);
    }

    private List<Long> freshMembers(int count, long head) {
        List<Long> members = jdbc.queryForList("SELECT m.member_id FROM member m WHERE m.login_id LIKE 'lt%'"
                + " AND m.status = 'ACTIVE' AND NOT EXISTS (SELECT 1 FROM reservation r JOIN event e"
                + " ON e.event_id = r.event_id WHERE r.member_id = m.member_id"
                + " AND (e.event_id = ? OR e.parent_event_id = ?))"
                + " ORDER BY m.member_id DESC LIMIT " + count, Long.class, head, head);
        assertThat(members).as("판매에 참여하지 않은 테스트 회원(lt%)이 있어야 한다").hasSize(count);
        return members;
    }

    private BookingTicketing booking(RoundIds round) {
        return bookingMapper.findBookingTicketing(round.ticketingId());
    }

    private boolean tryHold(RoundIds round, long memberId, List<Long> seatIds) {
        try {
            writer.hold(booking(round), memberId, seatIds, LocalDateTime.now(Policy.ZONE));
            return true;
        } catch (BookingException e) {
            if (e.getStatus() == HttpStatus.CONFLICT || e.getStatus() == HttpStatus.BAD_REQUEST) return false;
            throw e;
        }
    }

    /** 결제를 거친 것처럼 이 회원의 선점을 확정한다 */
    private void confirm(long memberId, RoundIds round) {
        jdbc.update("UPDATE layout_seat s JOIN reservation_item ri ON ri.seat_id = s.seat_id"
                + " JOIN reservation r ON r.reservation_id = ri.reservation_id"
                + " SET s.status = 'BOOKED', s.hold_member_id = NULL, s.hold_expires_at = NULL"
                + " WHERE r.member_id = ? AND r.event_id = ? AND ri.status = 'PENDING'", memberId, round.eventId());
        jdbc.update("UPDATE reservation_item ri JOIN reservation r ON r.reservation_id = ri.reservation_id"
                + " SET ri.status = 'CONFIRMED' WHERE r.member_id = ? AND r.event_id = ? AND ri.status = 'PENDING'",
                memberId, round.eventId());
        jdbc.update("UPDATE reservation SET status = 'CONFIRMED' WHERE member_id = ? AND event_id = ? AND status = 'PENDING'",
                memberId, round.eventId());
    }

    private int activeSeats(long memberId, RoundIds round) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reservation_item ri JOIN reservation r"
                + " ON r.reservation_id = ri.reservation_id WHERE r.member_id = ? AND r.event_id = ?"
                + " AND ri.status IN ('PENDING', 'CONFIRMED')", Integer.class, memberId, round.eventId());
    }

    private List<String> statuses(long head) {
        return jdbc.queryForList("SELECT status FROM event WHERE event_id = ? OR parent_event_id = ?",
                String.class, head, head);
    }

    // ---- 선점·매수·대기열 ----

    @Test
    void 두_회차의_같은_이름_좌석에_100건씩_섞어_선점하면_회차마다_정확히_1건만_성공한다() throws Exception {
        long head = registerApproved(4, 4, 2);
        List<RoundIds> rounds = rounds(head);
        assertThat(rounds).extracting(RoundIds::roundNo).containsExactly(1, 2);
        List<Long> members = freshMembers(REQUESTS, head);
        List<Long> seats = rounds.stream().map(round -> seat(round, FIRST_SEAT)).toList();
        assertThat(seats.get(0)).isNotEqualTo(seats.get(1));
        List<BookingTicketing> bookings = rounds.stream().map(this::booking).toList();

        AtomicInteger[] success = {new AtomicInteger(), new AtomicInteger()};
        AtomicInteger[] conflict = {new AtomicInteger(), new AtomicInteger()};
        run(REQUESTS * 2, i -> {
            int r = i % 2;
            try {
                writer.hold(bookings.get(r), members.get(i / 2), List.of(seats.get(r)), LocalDateTime.now(Policy.ZONE));
                success[r].incrementAndGet();
            } catch (BookingException e) {
                if (e.getStatus() != HttpStatus.CONFLICT) throw e;
                conflict[r].incrementAndGet();
            }
        });

        for (int r = 0; r < 2; r++) {
            assertThat(success[r].get()).as(r + 1 + "회차 성공").isEqualTo(1);
            assertThat(conflict[r].get()).as(r + 1 + "회차 충돌").isEqualTo(REQUESTS - 1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reservation_item WHERE seat_id = ?"
                    + " AND status IN ('PENDING', 'CONFIRMED')", Integer.class, seats.get(r))).isEqualTo(1);
        }
    }

    @Test
    void 매수_제한은_회차마다_따로_세고_한_회원의_동시_선점도_한도를_넘지_않는다() throws Exception {
        long head = registerApproved(30, 2, 2);
        List<RoundIds> rounds = rounds(head);
        RoundIds first = rounds.get(0);
        RoundIds second = rounds.get(1);
        List<Long> members = freshMembers(2, head);
        long member = members.get(0);

        assertThat(tryHold(first, member, List.of(seat(first, "R석 1열 1번"), seat(first, "R석 1열 2번")))).isTrue();
        confirm(member, first);
        assertThat(tryHold(second, member, List.of(seat(second, "R석 1열 1번"), seat(second, "R석 1열 2번")))).isTrue();
        assertThat(tryHold(first, member, List.of(seat(first, "R석 1열 3번")))).as("1회차 3번째 좌석").isFalse();
        assertThat(activeSeats(member, first)).isEqualTo(2);
        assertThat(activeSeats(member, second)).isEqualTo(2);

        long other = members.get(1);
        AtomicInteger success = new AtomicInteger();
        run(10, i -> {
            List<Long> pair = List.of(seat(second, "R석 1열 " + (3 + i * 2) + "번"),
                    seat(second, "R석 1열 " + (4 + i * 2) + "번"));
            if (tryHold(second, other, pair)) success.incrementAndGet();
        });
        assertThat(success.get()).isPositive();
        assertThat(activeSeats(other, second)).isEqualTo(2);
        assertThat(activeSeats(other, first)).isZero();
    }

    @Test
    void 회차2에서_반환된_좌석은_회차2_대기자에게만_구매권이_간다() {
        long head = registerApproved(4, 4, 2);
        List<RoundIds> rounds = rounds(head);
        List<Long> members = freshMembers(3, head);
        long holder = members.get(0);
        long firstWaiter = members.get(1);
        long secondWaiter = members.get(2);
        jdbc.update("INSERT INTO waitlist (event_id, member_id, qty, status) VALUES (?, ?, 1, 'WAITING')",
                rounds.get(0).eventId(), firstWaiter);
        jdbc.update("INSERT INTO waitlist (event_id, member_id, qty, status) VALUES (?, ?, 1, 'WAITING')",
                rounds.get(1).eventId(), secondWaiter);
        long seatId = seat(rounds.get(1), FIRST_SEAT);
        jdbc.update("UPDATE layout_seat SET status = 'HOLD', hold_member_id = ?, hold_expires_at = ? WHERE seat_id = ?",
                holder, LocalDateTime.now(Policy.ZONE).plusMinutes(1), seatId);

        tx.executeWithoutResult(status -> {
            jdbc.queryForList("SELECT seat_id FROM layout_seat WHERE seat_id = ? FOR UPDATE", seatId);
            seatReturn.returnHeldSeats(rounds.get(1).eventId(), List.of(seatId), holder);
        });

        List<Map<String, Object>> offers = jdbc.queryForList(
                "SELECT event_id, member_id FROM waitlist_offer WHERE seat_id = ? AND status = 'OFFERED'", seatId);
        assertThat(offers).hasSize(1);
        assertThat(((Number) offers.get(0).get("member_id")).longValue()).isEqualTo(secondWaiter);
        assertThat(((Number) offers.get(0).get("event_id")).longValue()).isEqualTo(rounds.get(1).eventId());
        assertThat(jdbc.queryForObject("SELECT status FROM waitlist WHERE event_id = ? AND member_id = ?",
                String.class, rounds.get(0).eventId(), firstWaiter)).isEqualTo("WAITING");
    }

    // ---- 회차 묶음 수정 ----

    @Test
    void 같은_버전으로_묶음을_동시에_두_번_고치면_하나만_성공하고_모든_회차_배치도가_같아진다() throws Exception {
        long head = register(request("회차 동시 수정", 3, 2, 3));
        long headTicketing = rounds(head).get(0).ticketingId();
        // 이긴 쪽이 무엇인지 좌석 수와 회차 수로 가린다: 4석·2회차 대 6석·4회차
        Map<Integer, TicketingRegistrationRequest> plans = Map.of(
                4, request("회차 동시 수정 4", 4, 2, 2), 6, request("회차 동시 수정 6", 6, 2, 4));
        Map<Integer, Object> outcomes = new ConcurrentHashMap<>();
        List<Integer> keys = List.of(4, 6);
        run(2, i -> {
            int key = keys.get(i);
            try {
                registration.update(organizer, headTicketing, new UpdateRequest(0, plans.get(key)));
                outcomes.put(key, "OK");
            } catch (EditRejected e) {
                outcomes.put(key, e.rejection());
            }
        });

        assertThat(outcomes.values()).containsExactlyInAnyOrder("OK", EditRejection.VERSION_CONFLICT);
        int winner = outcomes.entrySet().stream().filter(e -> "OK".equals(e.getValue())).findFirst().orElseThrow().getKey();
        int winnerRounds = winner == 4 ? 2 : 4;
        List<RoundIds> rounds = rounds(head);
        assertThat(rounds).extracting(RoundIds::roundNo)
                .containsExactlyElementsOf(IntStream.rangeClosed(1, winnerRounds).boxed().toList());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM event WHERE parent_event_id = ?", Integer.class, head))
                .isEqualTo(winnerRounds - 1);
        for (RoundIds round : rounds) {
            Map<String, Object> layout = jdbc.queryForMap("SELECT l.version, l.grid_columns, e.title, e.status,"
                    + " (SELECT COUNT(*) FROM layout_seat s WHERE s.layout_id = l.layout_id) AS seat_count,"
                    + " (SELECT COUNT(*) FROM layout_object o WHERE o.layout_id = l.layout_id) AS object_count"
                    + " FROM seat_layout l JOIN event e ON e.layout_id = l.layout_id WHERE l.layout_id = ?",
                    round.layoutId());
            assertThat(((Number) layout.get("version")).intValue()).as(round.roundNo() + "회차 version").isEqualTo(1);
            assertThat(((Number) layout.get("seat_count")).intValue()).isEqualTo(winner);
            assertThat(((Number) layout.get("object_count")).intValue()).isEqualTo(1);
            assertThat(((Number) layout.get("grid_columns")).intValue()).isEqualTo(winner);
            assertThat(layout.get("title")).isEqualTo("회차 동시 수정 " + winner);
            assertThat(layout.get("status")).isEqualTo("PENDING");
        }
        var view = registration.detail(organizer, rounds.get(rounds.size() - 1).ticketingId());
        assertThat(view.ticketingId()).as("어느 회차로 열어도 대표 티켓팅").isEqualTo(headTicketing);
        assertThat(view.rounds()).hasSize(winnerRounds);
        assertThat(view.version()).isEqualTo(1);
    }

    @Test
    void 회차2_선점과_묶음_수정이_겹치면_둘_중_하나만_성공한다() throws Exception {
        long head = registerApproved(4, 4, 2);
        long member = freshMembers(1, head).get(0);
        for (int attempt = 0; attempt < 6; attempt++) {
            jdbc.update("UPDATE event SET status = 'APPROVED' WHERE event_id = ? OR parent_event_id = ?", head, head);
            List<RoundIds> rounds = rounds(head);
            RoundIds second = rounds.get(1);
            BookingTicketing ticketing = booking(second);
            long seatId = seat(second, FIRST_SEAT);
            int version = jdbc.queryForObject("SELECT version FROM seat_layout WHERE layout_id = ?",
                    Integer.class, rounds.get(0).layoutId());
            AtomicInteger holdOk = new AtomicInteger();
            AtomicInteger editOk = new AtomicInteger();
            run(2, i -> {
                if (i == 0) {
                    try {
                        writer.hold(ticketing, member, List.of(seatId), LocalDateTime.now(Policy.ZONE));
                        holdOk.incrementAndGet();
                    } catch (BookingException ignored) {
                        // 수정이 먼저 좌석을 바꿨다
                    }
                } else {
                    try {
                        registration.update(organizer, rounds.get(0).ticketingId(),
                                new UpdateRequest(version, request("회차 판매 테스트", 4, 4, 2)));
                        editOk.incrementAndGet();
                    } catch (EditRejected e) {
                        assertThat(e.rejection()).isEqualTo(EditRejection.SALES_STARTED);
                    }
                }
            });
            assertThat(holdOk.get() + editOk.get()).as("시도 " + attempt).isEqualTo(1);
            if (holdOk.get() == 1) {
                jdbc.update("DELETE ri FROM reservation_item ri JOIN reservation r ON r.reservation_id = ri.reservation_id"
                        + " WHERE r.member_id = ? AND r.event_id = ?", member, second.eventId());
                jdbc.update("DELETE FROM reservation WHERE member_id = ? AND event_id = ?", member, second.eventId());
                jdbc.update("UPDATE layout_seat SET status = 'AVAILABLE', hold_member_id = NULL, hold_expires_at = NULL"
                        + " WHERE seat_id = ?", seatId);
            }
        }
    }

    // ---- 승인·숨김·공개 범위 ----

    @Test
    void 승인_반려_숨김은_대표와_모든_회차에_같이_적용된다() {
        long approved = registerApproved(4, 4, 3);
        assertThat(statuses(approved)).hasSize(3).containsOnly("APPROVED");

        long rejected = register(request("회차 반려 테스트", 4, 4, 3));
        review.reject(admin, rejected, "좌석 가격 확인");
        assertThat(statuses(rejected)).hasSize(3).containsOnly("REJECTED");

        long reporter = freshMembers(1, approved).get(0);
        jdbc.update("INSERT INTO report (reporter_member_id, target_type, target_id, reason_code)"
                + " VALUES (?, 'EVENT', ?, 'SPAM')", reporter, approved);
        long reportId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        reports.hideTarget(admin, reportId);
        assertThat(statuses(approved)).hasSize(3).containsOnly("HIDDEN");
    }

    @Test
    void 회차_행사는_목록_검색_추천_찜에_나오지_않고_대표만_나오며_회차_티켓팅은_열린다() {
        long head = registerApproved(4, 4, 2);
        List<RoundIds> rounds = rounds(head);
        RoundIds second = rounds.get(1);
        LocalDate today = LocalDate.now(Policy.ZONE);

        assertThat(eventMapper.findById(head)).isNotNull();
        assertThat(eventMapper.findById(second.eventId())).isNull();
        assertThat(eventMapper.findInPeriod(today, today.plusDays(30), null)).extracting(EventCard::getEventId)
                .contains(head).doesNotContain(second.eventId());
        assertThat(searchMapper.findVisibleIndexRows(head - 1, 1000)).extracting(EventIndexRow::eventId)
                .contains(head).doesNotContain(second.eventId());

        List<Long> members = freshMembers(2, head);
        assertThat(recommendationMapper.findCandidates(members.get(0), today, today.plusDays(14), 1000))
                .extracting(EventCard::getEventId).contains(head).doesNotContain(second.eventId());
        jdbc.update("INSERT INTO wishlist (member_id, event_id) VALUES (?, ?), (?, ?)",
                members.get(1), head, members.get(1), second.eventId());
        assertThat(wishlistMapper.findAll(members.get(1), new PageRequest(1, 100))).extracting(EventCard::getEventId)
                .containsExactly(head);

        var list = listing.list().events();
        assertThat(list).extracting(TicketingListingService.Event::id)
                .contains(rounds.get(0).ticketingId()).doesNotContain(second.ticketingId());
        var headCard = list.stream().filter(e -> e.id() == rounds.get(0).ticketingId()).findFirst().orElseThrow();
        assertThat(headCard.roundCount()).isEqualTo(2);

        var detail = listing.findDetail(second.ticketingId());
        assertThat(detail).isNotNull();
        assertThat(detail.event().eventId()).isEqualTo(second.eventId());
        assertThat(detail.event().headEventId()).isEqualTo(head);
        assertThat(detail.event().roundNo()).isEqualTo(2);
        assertThat(detail.event().showStartsAt()).isNotNull();
        assertThat(detail.rounds()).extracting(TicketingListingService.Round::ticketingId)
                .containsExactly(rounds.get(0).ticketingId(), second.ticketingId());
        assertThat(detail.rounds()).allSatisfy(round -> {
            assertThat(round.open()).isTrue();
            assertThat(round.available()).isEqualTo(4);
            assertThat(round.holding()).isZero();
        });
        assertThat(detail.rounds().get(0).closesAt()).as("1회차 판매는 1회차 시작에 끝난다")
                .isEqualTo(detail.rounds().get(0).startsAt());

        var eventSchedules = schedules.findSchedules(head);
        assertThat(eventSchedules.schedules()).extracting(EventScheduleService.Schedule::ticketingId)
                .containsExactly(rounds.get(0).ticketingId(), second.ticketingId());
        assertThat(eventSchedules.schedules()).allMatch(EventScheduleService.Schedule::bookable);
        assertThat(schedules.findBookableOn(today.plusDays(6))).filteredOn(b -> b.eventId() == head)
                .singleElement().satisfies(b -> {
                    assertThat(b.ticketingId()).isEqualTo(second.ticketingId());
                    assertThat(b.roundNo()).isEqualTo(2);
                });
    }

    // ---- 검표 ----

    @Test
    void 회차2_티켓은_회차1_검표에서_거절되고_회차2_검표에서_입장된다() {
        long head = registerApproved(4, 4, 2);
        List<RoundIds> rounds = rounds(head);
        RoundIds second = rounds.get(1);
        long member = freshMembers(1, head).get(0);
        long seatId = seat(second, FIRST_SEAT);
        assertThat(tryHold(second, member, List.of(seatId))).isTrue();
        confirm(member, second);
        long itemId = jdbc.queryForObject("SELECT reservation_item_id FROM reservation_item WHERE seat_id = ?"
                + " AND status = 'CONFIRMED'", Long.class, seatId);
        String secret = "ab".repeat(32);
        jdbc.update("INSERT INTO ticket (reservation_item_id, member_id, event_id, seat_id, qr_secret)"
                + " VALUES (?, ?, ?, ?, ?)", itemId, member, second.eventId(), seatId, secret);
        long ticketId = jdbc.queryForObject("SELECT ticket_id FROM ticket WHERE reservation_item_id = ?", Long.class, itemId);
        // 두 회차 모두 지금 검표 시간 안으로 옮긴다
        LocalDateTime now = LocalDateTime.now(Policy.ZONE).withNano(0);
        for (RoundIds round : rounds) {
            jdbc.update("UPDATE ticketing SET show_starts_at = ?, show_ends_at = ? WHERE ticketing_id = ?",
                    now.plusHours(1), now.plusHours(3), round.ticketingId());
        }

        String payload = TicketQrCodec.payload(ticketId, secret, System.currentTimeMillis());
        CheckinResult wrongGate = checks.checkin(rounds.get(0).ticketingId(), organizer, payload);
        assertThat(wrongGate.ok()).isFalse();
        assertThat(wrongGate.reason()).isEqualTo("다른 행사의 티켓이에요.");

        CheckinResult rightGate = checks.checkin(second.ticketingId(), organizer, payload);
        assertThat(rightGate.ok()).isTrue();
        assertThat(rightGate.ticketId()).isEqualTo(ticketId);
    }

    private interface Body {
        void run(int index) throws Exception;
    }

    private static void run(int requests, Body body) throws Exception {
        CountDownLatch ready = new CountDownLatch(requests);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            int index = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                body.run(index);
                return null;
            }));
        }
        ready.await();
        start.countDown();
        for (Future<?> future : futures) future.get();
        pool.shutdown();
    }
}
