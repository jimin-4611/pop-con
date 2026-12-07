package com.popcon.event.service;

import com.popcon.event.domain.Event;
import com.popcon.event.dto.EventScheduleRow;
import com.popcon.event.mapper.EventMapper;
import com.popcon.event.mapper.EventScheduleMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** [P][C-05] 회차 표시와 예매 가능 판정 */
class EventScheduleServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T03:00:00Z"), ZoneId.of("Asia/Seoul"));

    @Test
    void 시작_전이고_남은_입장권이_있거나_티켓팅이_있는_회차만_예매_가능() {
        assertThat(schedule("SCHEDULED", NOW.plusDays(1), null, 5).bookable()).isTrue();
        assertThat(schedule("SCHEDULED", NOW.plusDays(1), null, 0).bookable()).isFalse();
        assertThat(schedule("SCHEDULED", NOW.minusMinutes(1), null, 5).bookable()).isFalse();
        assertThat(schedule("CANCELLED", NOW.plusDays(1), null, 5).bookable()).isFalse();
        // 입장권이 없는 회차는 행사에 티켓팅이 있을 때만
        assertThat(schedule("SCHEDULED", NOW.plusDays(1), 7L, null).bookable()).isTrue();
        assertThat(schedule("SCHEDULED", NOW.plusDays(1), null, null).bookable()).isFalse();
    }

    @Test
    void 인원_예약_회차는_예매_오픈_전이면_남은_입장권이_있어도_예매_불가() {
        assertThat(entrySchedule(NOW.plusMinutes(1)).bookable()).isFalse();
        assertThat(entrySchedule(NOW.plusMinutes(1)).bookingOpensAt()).isEqualTo(NOW.plusMinutes(1));
        assertThat(entrySchedule(NOW).bookable()).isTrue();
        assertThat(entrySchedule(NOW.minusDays(1)).bookable()).isTrue();
    }

    @Test
    void 인원_예약_회차의_예매_마감은_행사_마감과_회차_시작_중_이른_것() {
        // [BBE-13] 행사 전체 마감이 회차보다 늦으면 회차 시작이 마감이다
        LocalDateTime startsAt = NOW.plusDays(3);
        EventScheduleRow early = new EventScheduleRow(1L, 1, startsAt, startsAt.plusHours(1), "SCHEDULED",
                null, 30, 5, NOW.plusDays(10), null, NOW.minusDays(1));
        assertThat(EventScheduleService.toSchedule(early, null, NOW).bookingClosesAt()).isEqualTo(startsAt);

        // 행사 마감이 회차 시작보다 이르면 행사 마감 그대로
        EventScheduleRow late = new EventScheduleRow(2L, 2, startsAt, startsAt.plusHours(1), "SCHEDULED",
                null, 30, 5, NOW.plusDays(1), null, NOW.minusDays(1));
        assertThat(EventScheduleService.toSchedule(late, null, NOW).bookingClosesAt()).isEqualTo(NOW.plusDays(1));

        // 행사 마감이 없어도 회차 시작에서 닫힌다
        EventScheduleRow none = new EventScheduleRow(3L, 3, startsAt, startsAt.plusHours(1), "SCHEDULED",
                null, 30, 5, null, null, null);
        assertThat(EventScheduleService.toSchedule(none, null, NOW).bookingClosesAt()).isEqualTo(startsAt);

        // 지정석 회차는 티켓팅 마감을 그대로 보여 준다
        EventScheduleRow seat = new EventScheduleRow(4L, 4, startsAt, startsAt.plusHours(1), "SCHEDULED",
                7L, null, null, NOW.plusDays(10), null, NOW.minusDays(1));
        assertThat(EventScheduleService.toSchedule(seat, null, NOW).bookingClosesAt()).isEqualTo(NOW.plusDays(10));
    }

    @Test
    void 지정석_회차는_오픈_전에도_티켓팅_화면으로_보낼_수_있다() {
        // 오픈 카운트다운과 [T-18] 대기실(오픈 10분 전부터)은 티켓팅 화면에 있다. 좌석 선점은 티켓팅이 오픈 시각을 다시 본다
        EventScheduleRow row = new EventScheduleRow(1L, 1, NOW.plusDays(3), NOW.plusDays(3).plusHours(2), "SCHEDULED",
                7L, null, null, NOW.plusDays(2), null, NOW.plusHours(1));

        EventScheduleService.Schedule schedule = EventScheduleService.toSchedule(row, null, NOW);

        assertThat(schedule.bookable()).isTrue();
        assertThat(schedule.bookingOpensAt()).isEqualTo(NOW.plusHours(1));
    }

    @Test
    void 공개_행사가_아니면_null_있으면_회차와_티켓팅을_함께_준다() {
        EventMapper eventMapper = mock(EventMapper.class);
        EventScheduleMapper scheduleMapper = mock(EventScheduleMapper.class);
        EventScheduleService service = new EventScheduleService(eventMapper, scheduleMapper, CLOCK);
        assertThat(service.findSchedules(1L)).isNull();

        when(eventMapper.findById(1L)).thenReturn(new Event());
        when(scheduleMapper.findOpenTicketingId(eq(1L), any())).thenReturn(7L);
        when(scheduleMapper.findByEventId(1L)).thenReturn(List.of(
                new EventScheduleRow(11L, 1, NOW.plusDays(2), NOW.plusDays(2).plusHours(2), "SCHEDULED", null,
                        null, null)));

        EventScheduleService.Schedules result = service.findSchedules(1L);

        assertThat(result.ticketingId()).isEqualTo(7L);
        assertThat(result.schedules()).hasSize(1);
        assertThat(result.schedules().get(0).date()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(result.schedules().get(0).ticketingId()).isEqualTo(7L);
        assertThat(result.schedules().get(0).bookable()).isTrue();
    }

    private static EventScheduleService.Schedule entrySchedule(LocalDateTime opensAt) {
        EventScheduleRow row = new EventScheduleRow(1L, 1, NOW.plusDays(3), NOW.plusDays(3).plusHours(1), "SCHEDULED",
                null, 30, 5, NOW.plusDays(2), null, opensAt);
        return EventScheduleService.toSchedule(row, null, NOW);
    }

    private static EventScheduleService.Schedule schedule(String status, LocalDateTime startsAt, Long eventTicketing,
                                                          Integer remaining) {
        return EventScheduleService.toSchedule(new EventScheduleRow(1L, 1, startsAt, startsAt.plusHours(1), status,
                null, remaining == null ? null : 30, remaining), eventTicketing, NOW);
    }
}
