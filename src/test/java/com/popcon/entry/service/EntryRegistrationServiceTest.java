package com.popcon.entry.service;

import com.popcon.entry.dto.EntryInserts.NewEntryEvent;
import com.popcon.entry.dto.EntryInserts.NewSchedule;
import com.popcon.entry.dto.EntryInserts.NewVenue;
import com.popcon.entry.dto.EntryRegistrationRequest;
import com.popcon.entry.dto.EntryRegistrationRequest.Slot;
import com.popcon.entry.mapper.EntryRegistrationMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [P] 일반예매(입장권) 행사 등록: 방문 시간대 → 회차 + 권종 */
class EntryRegistrationServiceTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 1);
    private static final LocalDate END = LocalDate.of(2026, 12, 31);

    private EntryRegistrationMapper mapper;
    private EntryRegistrationService service;

    @BeforeEach
    void setUp() {
        mapper = mock(EntryRegistrationMapper.class);
        service = new EntryRegistrationService(mapper, new com.popcon.event.service.EventExtrasWriter(org.mockito.Mockito.mock(com.popcon.event.mapper.EventExtrasMapper.class)));
        when(mapper.isActiveOrganizer(5L)).thenReturn(true);
        doAnswer(inv -> { inv.<NewVenue>getArgument(0).setVenueId(3L); return 1; }).when(mapper).insertVenue(any());
        doAnswer(inv -> { inv.<NewEntryEvent>getArgument(0).setEventId(10L); return 1; }).when(mapper).insertEvent(any());
        AtomicLong scheduleIds = new AtomicLong(100);
        doAnswer(inv -> { inv.<NewSchedule>getArgument(0).setScheduleId(scheduleIds.incrementAndGet()); return 1; })
                .when(mapper).insertSchedule(any());
    }

    @Test
    void 방문_시간대를_날짜_시각_순으로_회차와_권종으로_만든다() {
        EntryRegistrationService.Result result = service.register(5L, request(List.of(
                new Slot(LocalDate.of(2026, 12, 2), LocalTime.of(14, 0), LocalTime.of(15, 0), 30),
                new Slot(LocalDate.of(2026, 12, 1), LocalTime.of(10, 0), LocalTime.of(11, 0), 20))));

        assertThat(result).isEqualTo(new EntryRegistrationService.Result(10L, 2));
        ArgumentCaptor<NewEntryEvent> event = ArgumentCaptor.forClass(NewEntryEvent.class);
        verify(mapper).insertEvent(event.capture());
        assertThat(event.getValue().getNormalizedTitle()).isEqualTo("겨울팝업2026");
        assertThat(event.getValue().getCategory()).isEqualTo("POPUP");
        assertThat(event.getValue().getPosterSource()).isEqualTo("API_URL");

        ArgumentCaptor<NewSchedule> schedules = ArgumentCaptor.forClass(NewSchedule.class);
        verify(mapper, times(2)).insertSchedule(schedules.capture());
        assertThat(schedules.getAllValues()).extracting(NewSchedule::getRoundNo).containsExactly(1, 2);
        assertThat(schedules.getAllValues().get(0).getStartsAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 10, 0));
        verify(mapper).insertTicketType(10L, 101L, "일반", 15000, 20, 2, 0);
        verify(mapper).insertTicketType(10L, 102L, "일반", 15000, 30, 2, 0);
    }

    @Test
    void 주최사가_아니면_403() {
        when(mapper.isActiveOrganizer(5L)).thenReturn(false);
        assertThatThrownBy(() -> service.register(5L, request(List.of(
                new Slot(START, LocalTime.of(10, 0), LocalTime.of(11, 0), 20)))))
                .isInstanceOfSatisfying(EntryException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(mapper, never()).insertEvent(any());
    }

    @Test
    void 기간_밖_시간대_시작_종료_뒤바뀜_중복은_400() {
        assertThatThrownBy(() -> service.register(5L, request(List.of(
                new Slot(END.plusDays(1), LocalTime.of(10, 0), LocalTime.of(11, 0), 20)))))
                .hasMessageContaining("행사 기간");
        assertThatThrownBy(() -> service.register(5L, request(List.of(
                new Slot(START, LocalTime.of(11, 0), LocalTime.of(10, 0), 20)))))
                .hasMessageContaining("종료 시각");
        assertThatThrownBy(() -> service.register(5L, request(List.of(
                new Slot(START, LocalTime.of(10, 0), LocalTime.of(11, 0), 20),
                new Slot(START, LocalTime.of(10, 0), LocalTime.of(12, 0), 20)))))
                .hasMessageContaining("겹쳐요");
        assertThatThrownBy(() -> EntryRegistrationService.validPoster("javascript:alert(1)"))
                .isInstanceOf(EntryException.class);
        verify(mapper, never()).insertVenue(any());
    }

    @Test
    void 직접_올린_포스터_경로도_받는다() {
        assertThat(EntryRegistrationService.validPoster(" /uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png ")).isEqualTo("/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png");
        assertThatThrownBy(() -> EntryRegistrationService.validPoster("/uploads/images/../../etc/passwd"))
                .isInstanceOf(EntryException.class);
    }

    private static EntryRegistrationRequest request(List<Slot> slots) {
        return new EntryRegistrationRequest(" 겨울 팝업 2026 ", "popup", "설명", "https://example.com/p.jpg",
                "성수 에스팩토리", "서울 성동구", START, END,
                LocalDateTime.of(2026, 11, 20, 10, 0), LocalDateTime.of(2026, 12, 31, 18, 0), 2, 15000, slots);
    }
}
