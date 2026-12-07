package com.popcon.event.service;

import org.springframework.beans.factory.annotation.Autowired;
import com.popcon.common.constant.Policy;
import com.popcon.event.dto.BookableTicketingRow;
import com.popcon.event.dto.EventScheduleRow;
import com.popcon.event.mapper.EventMapper;
import com.popcon.event.mapper.EventScheduleMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * [P][C-05] 행사 상세의 "관람 일자 / 회차" 칸과 [C-04] 캘린더 "날짜별 바로 예매".
 * 회차는 event_schedule, 남은 수량은 그 회차 입장권(entry_ticket_type) 합계, 지정석은 연결된 티켓팅으로 보낸다.
 */
@Service
public class EventScheduleService {

    /**
     * @param bookable 지금 예매할 수 있는 회차: 예정(SCHEDULED)이고 아직 시작 전이며, 예매 마감 전이고,
     *                 티켓팅이 있거나 입장권이 남아 있다. 인원 예약(입장권) 회차는 예매 오픈 뒤여야 한다
     * @param bookingClosesAt 이 회차의 예매 마감 (지정석은 회차 티켓팅, 인원 예약은 행사의 예약 접수 마감과 회차 시작 중 이른 것). 없으면 null
     * @param bookingOpensAt 이 회차의 예매 오픈 (지정석은 회차 티켓팅, 인원 예약은 권종·행사 접수 시작). 없으면 null
     */
    public record Schedule(long scheduleId, int roundNo, LocalDate date, LocalDateTime startsAt, LocalDateTime endsAt,
                           String status, Long ticketingId, Integer capacity, Integer remaining, boolean bookable,
                           String cast, LocalDateTime bookingClosesAt, LocalDateTime bookingOpensAt) {
    }

    /** ticketingId: 행사에 연결된 판매 중·오픈 예정 지정석 티켓팅 (없으면 null) */
    public record Schedules(Long ticketingId, List<Schedule> schedules) {
    }

    public record Bookable(long eventId, String title, long ticketingId, Long scheduleId, LocalDateTime startsAt,
                           Integer roundNo) {
    }

    private final EventMapper eventMapper;
    private final EventScheduleMapper scheduleMapper;
    private final Clock clock;

    @Autowired
    public EventScheduleService(EventMapper eventMapper, EventScheduleMapper scheduleMapper) {
        this(eventMapper, scheduleMapper, Clock.system(Policy.ZONE));
    }

    EventScheduleService(EventMapper eventMapper, EventScheduleMapper scheduleMapper, Clock clock) {
        this.eventMapper = eventMapper;
        this.scheduleMapper = scheduleMapper;
        this.clock = clock;
    }

    /** 공개 행사가 아니면 null */
    @Transactional(readOnly = true)
    public Schedules findSchedules(long eventId) {
        if (eventMapper.findById(eventId) == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Long ticketingId = scheduleMapper.findOpenTicketingId(eventId, now);
        List<Schedule> schedules = scheduleMapper.findByEventId(eventId).stream()
                .map(row -> toSchedule(row, ticketingId, now))
                .toList();
        return new Schedules(ticketingId, schedules);
    }

    @Transactional(readOnly = true)
    public List<Bookable> findBookableOn(LocalDate date) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<BookableTicketingRow> rows =
                scheduleMapper.findBookableOn(date, date.atStartOfDay(), date.plusDays(1).atStartOfDay(), now);
        return rows.stream()
                .map(r -> new Bookable(r.eventId(), r.title(), r.ticketingId(), r.scheduleId(), r.startsAt(),
                        r.roundNo()))
                .toList();
    }

    static Schedule toSchedule(EventScheduleRow row, Long eventTicketingId, LocalDateTime now) {
        Long ticketingId = row.ticketingId() != null ? row.ticketingId() : eventTicketingId;
        // 지정석 회차는 오픈 전에도 티켓팅 화면(오픈 카운트다운, [T-18] 오픈 10분 전부터 대기실)으로 보내야 해서 오픈 시각을 보지 않는다.
        // 인원 예약은 이 화면에서 바로 선점하므로 오픈 전이면 막는다 (선점은 EntryTicketService가 다시 검사한다)
        boolean opened = ticketingId != null || row.saleOpensAt() == null || !row.saleOpensAt().isAfter(now);
        LocalDateTime closesAt = ticketingId != null ? row.saleClosesAt()
                : entryClosesAt(row.saleClosesAt(), row.startsAt());
        boolean open = "SCHEDULED".equals(row.status()) && row.startsAt() != null && row.startsAt().isAfter(now)
                && opened && (closesAt == null || closesAt.isAfter(now));
        boolean available = row.remaining() != null ? row.remaining() > 0 : ticketingId != null;
        return new Schedule(row.scheduleId(), row.roundNo() == null ? 0 : row.roundNo(),
                row.startsAt() == null ? null : row.startsAt().toLocalDate(), row.startsAt(), row.endsAt(),
                row.status(), ticketingId, row.capacity(), row.remaining(), open && available, row.castInfo(),
                closesAt, row.saleOpensAt());
    }

    /**
     * [BBE-13] 인원 예약 회차의 예매 마감: 행사의 예약 접수 마감과 회차 시작 중 이른 것.
     * 선점(EntryTicketService.closesAt)도 회차가 시작하면 판매를 끝내므로, 행사 전체 마감을 회차마다 그대로 보여 주지 않는다.
     * TODO(확인 필요): 권종별 판매 종료(entry_ticket_type.sale_ends_at)는 회차 줄에 없어 반영하지 않는다
     */
    static LocalDateTime entryClosesAt(LocalDateTime eventCloses, LocalDateTime startsAt) {
        if (startsAt != null && (eventCloses == null || startsAt.isBefore(eventCloses))) {
            return startsAt;
        }
        return eventCloses;
    }
}
