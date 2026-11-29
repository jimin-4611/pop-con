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

    private static EventScheduleService.Schedule schedule(String status, LocalDateTime startsAt, Long eventTicketing,
                                                          Integer remaining) {
        return EventScheduleService.toSchedule(new EventScheduleRow(1L, 1, startsAt, startsAt.plusHours(1), status,
                null, remaining == null ? null : 30, remaining), eventTicketing, NOW);
    }
}
