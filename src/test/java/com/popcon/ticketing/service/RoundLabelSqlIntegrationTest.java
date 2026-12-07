package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.groupbooking.mapper.GroupBookingMapper;
import com.popcon.notification.mapper.NotificationLookupMapper;
import com.popcon.ticketbook.mapper.TicketbookMapper;
import com.popcon.ticketing.dto.TicketingRegistrationRequest;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Category;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Facility;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Round;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Seat;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.waitlist.mapper.WaitlistMapper;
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
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [P][T][H-01][N-03] 회차 번호를 싣는 조회 SQL을 실제 MySQL로: 대기·응모 직후 응답(WaitlistMapper.findTicketing),
 * 알림 문구(NotificationLookupMapper), 그룹 예매 알림(GroupBookingMapper.findHeader), 티켓북(TicketbookMapper).
 * 2회차 묶음을 등록해 2회차 티켓 한 장을 만든다. 회차가 없는 단일 행사는 null이어야 한다.
 * 로컬 DB에서만 (POPCON_DB_INTEGRATION=true). 만든 행은 끝나면 지운다.
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
})
@ActiveProfiles({"local", "cluster"})
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Timeout(120)
class RoundLabelSqlIntegrationTest {
    private static final String SEAT = "R석 1열 1번";

    @Autowired TicketingRegistrationService registration;
    @Autowired TicketingReviewService review;
    @Autowired SeatHoldWriter writer;
    @Autowired TicketingBookingMapper bookingMapper;
    @Autowired WaitlistMapper waitlistMapper;
    @Autowired NotificationLookupMapper lookupMapper;
    @Autowired GroupBookingMapper groupMapper;
    @Autowired TicketbookMapper ticketbookMapper;
    @Autowired JdbcTemplate jdbc;

    private Long head;
    private Long singleEvent;
    private Long groupId;

    @AfterEach
    void cleanUp() {
        if (groupId != null) jdbc.update("DELETE FROM group_booking WHERE group_booking_id = ?", groupId);
        if (singleEvent != null) jdbc.update("DELETE FROM event WHERE event_id = ?", singleEvent);
        if (head == null) return;
        List<Map<String, Object>> group = jdbc.queryForList("SELECT event_id, layout_id, venue_id FROM event"
                + " WHERE event_id = ? OR parent_event_id = ? ORDER BY parent_event_id IS NULL, event_id", head, head);
        for (Map<String, Object> event : group) {
            Object eventId = event.get("event_id");
            jdbc.update("DELETE FROM ticket WHERE event_id = ?", eventId);
            jdbc.update("DELETE FROM reservation_item WHERE event_id = ?", eventId);
            jdbc.update("DELETE FROM reservation WHERE event_id = ?", eventId);
        }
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

    @Test
    void 회차_행사의_조회는_회차_번호를_싣고_단일_행사는_비워_둔다() {
        long organizer = jdbc.queryForObject("SELECT m.member_id FROM member m"
                + " JOIN member_partner_type p ON p.member_id = m.member_id"
                + " WHERE m.role = 'ROLE_PARTNER' AND m.status = 'ACTIVE' AND p.partner_type = 'ORGANIZER'"
                + " ORDER BY m.member_id LIMIT 1", Long.class);
        long admin = jdbc.queryForObject("SELECT member_id FROM member WHERE role = 'ROLE_ADMIN' AND status = 'ACTIVE'"
                + " ORDER BY member_id LIMIT 1", Long.class);
        head = registration.register(organizer, request()).eventId();
        review.approve(admin, head, jdbc.queryForObject("SELECT l.version FROM seat_layout l JOIN event e ON e.layout_id = l.layout_id"
                + " WHERE e.event_id = ?", Integer.class, head));
        Map<String, Object> second = jdbc.queryForMap("SELECT t.ticketing_id, t.event_id, t.seat_layout_id"
                + " FROM event_schedule s JOIN ticketing t ON t.ticketing_id = s.ticketing_id"
                + " WHERE s.event_id = ? AND s.round_no = 2", head);
        long ticketingId = ((Number) second.get("ticketing_id")).longValue();
        long eventId = ((Number) second.get("event_id")).longValue();
        long seatId = jdbc.queryForObject("SELECT seat_id FROM layout_seat WHERE layout_id = ? AND name = ?",
                Long.class, second.get("seat_layout_id"), SEAT);
        long member = jdbc.queryForObject("SELECT member_id FROM member WHERE login_id LIKE 'lt%' AND status = 'ACTIVE'"
                + " ORDER BY member_id DESC LIMIT 1", Long.class);

        writer.hold(bookingMapper.findBookingTicketing(ticketingId), member, List.of(seatId),
                LocalDateTime.now(Policy.ZONE));
        jdbc.update("UPDATE reservation_item SET status = 'CONFIRMED' WHERE seat_id = ? AND status = 'PENDING'", seatId);
        jdbc.update("UPDATE reservation SET status = 'CONFIRMED' WHERE member_id = ? AND event_id = ?", member, eventId);
        long itemId = jdbc.queryForObject("SELECT reservation_item_id FROM reservation_item WHERE seat_id = ?"
                + " AND status = 'CONFIRMED'", Long.class, seatId);
        jdbc.update("INSERT INTO ticket (reservation_item_id, member_id, event_id, seat_id, qr_secret)"
                + " VALUES (?, ?, ?, ?, ?)", itemId, member, eventId, seatId, "cd".repeat(32));
        long ticketId = jdbc.queryForObject("SELECT ticket_id FROM ticket WHERE reservation_item_id = ?", Long.class, itemId);

        assertThat(waitlistMapper.findTicketing(ticketingId).roundNo()).isEqualTo(2);
        assertThat(waitlistMapper.findTicketingByEvent(eventId).roundNo()).isEqualTo(2);
        assertThat(lookupMapper.findEventBrief(eventId).roundNo()).isEqualTo(2);
        assertThat(lookupMapper.findEventBriefByTicket(ticketId).roundNo()).isEqualTo(2);
        assertThat(lookupMapper.findEventBrief(head).roundNo()).isEqualTo(1);

        jdbc.update("INSERT INTO group_booking (event_id, leader_member_id, invite_code, status, expires_at)"
                + " VALUES (?, ?, LEFT(REPLACE(UUID(), '-', ''), 12), 'OPEN', NOW() + INTERVAL 1 HOUR)", eventId, member);
        groupId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        assertThat(groupMapper.findHeader(groupId).roundNo()).isEqualTo(2);

        LocalDateTime show = jdbc.queryForObject("SELECT show_starts_at FROM ticketing WHERE ticketing_id = ?",
                LocalDateTime.class, ticketingId);
        LocalDateTime yearStart = LocalDate.of(show.getYear(), 1, 1).atStartOfDay();
        assertThat(ticketbookMapper.findEntries(member, yearStart, yearStart.plusYears(1)))
                .filteredOn(entry -> entry.eventId() == eventId)
                .singleElement().satisfies(entry -> {
                    assertThat(entry.roundNo()).isEqualTo(2);
                    assertThat(entry.ticketCount()).isEqualTo(1);
                });

        jdbc.update("INSERT INTO event (title, normalized_title, category, sale_type, source, status, start_date,"
                + " end_date) VALUES ('단일 행사', '단일행사', 'POPUP', 'INFO', 'INTERNAL', 'APPROVED', CURRENT_DATE,"
                + " CURRENT_DATE)");
        singleEvent = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        assertThat(lookupMapper.findEventBrief(singleEvent).roundNo()).isNull();
    }

    private static TicketingRegistrationRequest request() {
        LocalDate first = LocalDate.now(Policy.ZONE).plusDays(5);
        List<Seat> seats = List.of(new Seat(SEAT, 1, 2, 50000), new Seat("R석 1열 2번", 2, 2, 50000));
        List<Round> rounds = List.of(new Round(first, LocalTime.of(19, 0), LocalTime.of(21, 0)),
                new Round(first.plusDays(1), LocalTime.of(19, 0), LocalTime.of(21, 0)));
        return new TicketingRegistrationRequest("회차 표시 테스트", Category.PERFORMANCE, "회차 표시", null, "회차 표시 공연장",
                "서울시 회차로 2", first, first.plusDays(2),
                LocalDateTime.now(Policy.ZONE).minusHours(1).truncatedTo(ChronoUnit.MINUTES),
                LocalDateTime.of(first.plusDays(30), LocalTime.of(23, 0)), 4, 2, 3,
                seats, List.of(new Facility("무대", "STAGE", 1, 1, 2, 1)), "{\"rounds\":2}", rounds);
    }
}
