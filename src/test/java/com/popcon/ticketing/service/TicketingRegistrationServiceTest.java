package com.popcon.ticketing.service;

import com.popcon.search.service.EventIndexChangedEvent;
import com.popcon.ticketing.dto.TicketingEditDtos.EditView;
import com.popcon.ticketing.dto.TicketingEditDtos.UpdateRequest;
import com.popcon.ticketing.dto.TicketingEditDtos.UpdateResult;
import com.popcon.ticketing.dto.TicketingRegistrationRequest;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Category;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Facility;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Seat;
import com.popcon.ticketing.mapper.TicketingEditMapper;
import com.popcon.ticketing.mapper.TicketingEditMapper.EditTarget;
import com.popcon.ticketing.mapper.TicketingEditMapper.EventChange;
import com.popcon.ticketing.repository.TicketingRegistrationRepository;
import com.popcon.ticketing.service.TicketingRegistrationService.EditRejected;
import com.popcon.ticketing.service.TicketingRegistrationService.EditRejection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [P-03] 등록한 티켓팅 수정 단위 테스트 */
class TicketingRegistrationServiceTest {
    private static final long OWNER = 5L;
    private static final long OTHER = 6L;
    private static final long TICKETING = 30L;
    private static final long EVENT = 20L;
    private static final long LAYOUT = 10L;
    private static final long VENUE = 40L;
    private static final String DRAFT = "{\"columns\":4,\"rows\":2,\"grades\":[],\"sections\":[],\"overrides\":{},\"facilities\":[]}";

    private TicketingRegistrationRepository repository;
    private TicketingEditMapper mapper;
    private ApplicationEventPublisher events;
    private TicketingRegistrationService service;
    private com.popcon.event.mapper.AddressRegionMapper regionMapper;
    /** 등록 검사(지난 회차·마감)의 기준 시각 */
    private static final java.time.Clock NOW = java.time.Clock.fixed(
            LocalDateTime.of(2026, 12, 1, 9, 0).atZone(com.popcon.common.constant.Policy.ZONE).toInstant(),
            com.popcon.common.constant.Policy.ZONE);
    private static final TicketingRegistrationRequest.Round ROUND = new TicketingRegistrationRequest.Round(
            LocalDate.of(2026, 12, 24), java.time.LocalTime.of(19, 0), java.time.LocalTime.of(21, 0));

    @BeforeEach
    void setUp() {
        repository = mock(TicketingRegistrationRepository.class);
        mapper = mock(TicketingEditMapper.class);
        events = mock(ApplicationEventPublisher.class);
        regionMapper = mock(com.popcon.event.mapper.AddressRegionMapper.class);
        service = new TicketingRegistrationService(repository, mapper, events,
                new com.popcon.event.service.EventExtrasWriter(org.mockito.Mockito.mock(com.popcon.event.mapper.EventExtrasMapper.class)),
                new com.popcon.event.service.AddressRegionResolver(regionMapper), NOW);
        when(repository.isActiveOrganizer(OWNER)).thenReturn(true);
        when(repository.isActiveOrganizer(OTHER)).thenReturn(true);
        when(mapper.updateVenue(VENUE, OWNER, "새 공연장", "서울시 새 주소", null, null)).thenReturn(1);
        when(mapper.updateEvent(eq(EVENT), eq(OWNER), any(), anyList())).thenReturn(1);
    }

    private static EditTarget target(String status, String editorDraft) {
        return new EditTarget(TICKETING, EVENT, LAYOUT, VENUE, OWNER, status, status.equals("REJECTED") ? "좌석 가격 확인" : null,
                "예전 공연", "PERFORMANCE", "설명", null, "예전 공연장", "서울시 예전 주소",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 21),
                LocalDateTime.of(2026, 12, 10, 20, 0), LocalDateTime.of(2026, 12, 19, 20, 0), 2,
                3, editorDraft, 4, 2);
    }

    private static TicketingRegistrationRequest request(String editorDraft) {
        return new TicketingRegistrationRequest(" 새 공연 ", Category.PERFORMANCE, "바뀐 설명", "", "새 공연장", "서울시 새 주소",
                LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 25),
                LocalDateTime.of(2026, 12, 12, 20, 0), LocalDateTime.of(2026, 12, 23, 20, 0), 4, 4, 2,
                List.of(new Seat("VIP석 1열 1번", 1, 2, 90000), new Seat("R석 1열 2번", 2, 2, 50000)),
                List.of(new Facility("무대", "STAGE", 1, 1, 4, 1)), editorDraft, List.of(ROUND));
    }

    private UpdateResult update(long memberId, int version, String editorDraft) {
        return service.update(memberId, TICKETING, new UpdateRequest(version, request(editorDraft)));
    }

    private static EditRejection rejectionOf(Runnable call) {
        try {
            call.run();
        } catch (EditRejected e) {
            return e.rejection();
        }
        throw new AssertionError("수정이 거절되지 않았다");
    }

    private void verifyNothingWritten() {
        verify(mapper, never()).updateEvent(anyLong(), anyLong(), any(), anyList());
        verify(mapper, never()).deleteSeats(anyLong());
        verify(mapper, never()).insertSeats(anyLong(), anyList());
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void 다른_주최사의_티켓팅은_열지도_고치지도_못한다() {
        when(mapper.findTarget(TICKETING)).thenReturn(target("PENDING", DRAFT));

        assertThat(rejectionOf(() -> service.detail(OTHER, TICKETING))).isEqualTo(EditRejection.NOT_FOUND);
        assertThat(rejectionOf(() -> update(OTHER, 3, DRAFT))).isEqualTo(EditRejection.NOT_FOUND);
        verify(mapper, never()).bumpLayout(anyLong(), anyInt(), anyString(), anyInt(), anyInt(), any());
        verifyNothingWritten();
    }

    @Test
    void 주최사가_아니면_수정할_수_없다() {
        when(repository.isActiveOrganizer(OWNER)).thenReturn(false);

        assertThatThrownBy(() -> update(OWNER, 3, DRAFT)).isInstanceOf(TicketingRegistrationService.OrganizerRequired.class);
        verifyNothingWritten();
    }

    @Test
    void 판매_흔적이_있으면_화면은_막힌_이유를_보이고_저장은_거절한다() {
        when(mapper.findTarget(TICKETING)).thenReturn(target("APPROVED", DRAFT));
        when(mapper.hasSaleTrace(EVENT, LAYOUT)).thenReturn(true);
        when(mapper.bumpLayout(LAYOUT, 3, "새 공연장", 4, 2, DRAFT)).thenReturn(1);

        EditView view = service.detail(OWNER, TICKETING);
        assertThat(view.editable()).isFalse();
        assertThat(view.blockedReason()).isEqualTo(EditRejection.SALES_STARTED.message);

        assertThat(rejectionOf(() -> update(OWNER, 3, DRAFT))).isEqualTo(EditRejection.SALES_STARTED);
        verifyNothingWritten();
    }

    @Test
    void 종료된_티켓팅은_수정할_수_없다() {
        when(mapper.findTarget(TICKETING)).thenReturn(target("ENDED", DRAFT));

        assertThat(service.detail(OWNER, TICKETING).editable()).isFalse();
        assertThat(rejectionOf(() -> update(OWNER, 3, DRAFT))).isEqualTo(EditRejection.NOT_EDITABLE);
        verifyNothingWritten();
    }

    @Test
    void 버전이_다르면_다른_곳에서_먼저_고친_것으로_거절한다() {
        when(mapper.findTarget(TICKETING)).thenReturn(target("PENDING", DRAFT));
        when(mapper.bumpLayout(LAYOUT, 2, "새 공연장", 4, 2, DRAFT)).thenReturn(0);

        EditRejection rejection = rejectionOf(() -> update(OWNER, 2, DRAFT));

        assertThat(rejection).isEqualTo(EditRejection.VERSION_CONFLICT);
        assertThat(rejection.status.value()).isEqualTo(409);
        verifyNothingWritten();
    }

    @Test
    void 저장하면_다시_심사_대기가_되고_좌석을_통째로_바꾸고_다시_색인한다() {
        when(mapper.findTarget(TICKETING)).thenReturn(target("APPROVED", DRAFT));
        when(mapper.bumpLayout(LAYOUT, 3, "새 공연장", 4, 2, DRAFT)).thenReturn(1);

        UpdateResult result = update(OWNER, 3, DRAFT);

        assertThat(result.status()).isEqualTo("PENDING");
        assertThat(result.version()).isEqualTo(4);
        ArgumentCaptor<EventChange> change = ArgumentCaptor.forClass(EventChange.class);
        verify(mapper).updateEvent(eq(EVENT), eq(OWNER), change.capture(), eq(List.of("PENDING", "REJECTED", "APPROVED")));
        assertThat(change.getValue().title()).isEqualTo("새 공연");
        assertThat(change.getValue().normalizedTitle()).isEqualTo("새공연");
        assertThat(change.getValue().minPrice()).isEqualTo(50000);
        assertThat(change.getValue().maxPrice()).isEqualTo(90000);
        assertThat(change.getValue().venueId()).isEqualTo(VENUE);
        assertThat(change.getValue().posterSource()).isEqualTo("NONE");
        verify(mapper).updateRoundTicketing(TICKETING, LocalDateTime.of(2026, 12, 12, 20, 0),
                LocalDateTime.of(2026, 12, 23, 20, 0), 4, LocalDateTime.of(2026, 12, 24, 19, 0),
                LocalDateTime.of(2026, 12, 24, 21, 0));
        verify(mapper).deleteSeats(LAYOUT);
        verify(mapper).deleteObjects(LAYOUT);
        verify(mapper).insertSeats(LAYOUT, request(DRAFT).seats());
        verify(mapper).insertObjects(LAYOUT, request(DRAFT).facilities());
        verify(events).publishEvent(new EventIndexChangedEvent(EVENT));
    }

    @Test
    void 예전_배치도는_편집기_상태_없이_열리고_지금_좌석을_그대로_보내면_유지된다() {
        when(mapper.findTarget(TICKETING)).thenReturn(target("REJECTED", null));
        List<Seat> seats = request(null).seats();
        when(mapper.findSeats(LAYOUT)).thenReturn(seats);
        when(mapper.findFacilities(LAYOUT)).thenReturn(List.of());
        when(mapper.bumpLayout(LAYOUT, 3, "새 공연장", 4, 2, null)).thenReturn(1);

        EditView view = service.detail(OWNER, TICKETING);
        assertThat(view.editorDraft()).isNull();
        assertThat(view.editable()).isTrue();
        assertThat(view.rejectReason()).isEqualTo("좌석 가격 확인");
        assertThat(view.layout().seatCount()).isEqualTo(2);
        assertThat(view.layout().seats()).isEqualTo(seats);

        assertThat(update(OWNER, 3, null).status()).isEqualTo("PENDING");
        verify(mapper).bumpLayout(eq(LAYOUT), eq(3), eq("새 공연장"), eq(4), eq(2), isNull());
        verify(mapper).insertSeats(LAYOUT, seats);
    }

    @Test
    void 같이_쓰는_장소면_고치지_않고_새로_만든다() {
        when(mapper.findTarget(TICKETING)).thenReturn(target("PENDING", DRAFT));
        when(mapper.bumpLayout(LAYOUT, 3, "새 공연장", 4, 2, DRAFT)).thenReturn(1);
        when(mapper.updateVenue(VENUE, OWNER, "새 공연장", "서울시 새 주소", null, null)).thenReturn(0);
        when(mapper.insertVenue(any())).thenAnswer(invocation -> {
            invocation.<TicketingEditMapper.NewVenue>getArgument(0).venueId = 77L;
            return 1;
        });

        update(OWNER, 3, DRAFT);

        ArgumentCaptor<EventChange> change = ArgumentCaptor.forClass(EventChange.class);
        verify(mapper).updateEvent(eq(EVENT), eq(OWNER), change.capture(), anyList());
        assertThat(change.getValue().venueId()).isEqualTo(77L);
    }

    @Test
    void 편집기_상태는_JSON_객체만_받는다() {
        when(mapper.findTarget(TICKETING)).thenReturn(target("PENDING", DRAFT));

        for (String bad : List.of("[1,2]", "\"text\"", "{\"a\":1} trailing", "{", "")) {
            assertThatThrownBy(() -> update(OWNER, 3, bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        String huge = "{\"pad\":\"" + "가".repeat(400_000) + "\"}";
        assertThatThrownBy(() -> update(OWNER, 3, huge)).isInstanceOf(IllegalArgumentException.class);
        verify(mapper, never()).bumpLayout(anyLong(), anyInt(), anyString(), anyInt(), anyInt(), any());
    }

    /** [P] 좌석이 많아도 한 건씩 INSERT하지 않는다: 배치도를 DB로 내보낸 뒤 1,000행씩 여러 행 INSERT */
    @Test
    @SuppressWarnings("unchecked")
    void 등록하면_좌석은_여러_행_INSERT로_나눠_넣고_한_건씩_저장하지_않는다() {
        List<Seat> seats = new java.util.ArrayList<>();
        for (int row = 2; row <= 26; row++) {
            for (int col = 1; col <= 100; col++) {
                seats.add(new Seat("S" + row + "-" + col, col, row, 30000));
            }
        }
        var request = new TicketingRegistrationRequest("대형 공연", Category.PERFORMANCE, "설명", "", "큰 공연장", "서울시 주소",
                LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 25),
                LocalDateTime.of(2026, 12, 12, 20, 0), LocalDateTime.of(2026, 12, 23, 20, 0), 4, 100, 26,
                seats, List.of(new Facility("무대", "STAGE", 1, 1, 100, 1)), null, List.of(ROUND));
        org.mockito.Mockito.doAnswer(invocation -> {
            // persist가 ID를 채우는 것처럼 (배치도는 LAYOUT, 나머지는 아무 값)
            Object entity = invocation.getArgument(0);
            var id = entity.getClass().getDeclaredField("id");
            id.setAccessible(true);
            id.set(entity, entity instanceof com.popcon.ticketing.domain.RegistrationLayout ? LAYOUT : 1L);
            return null;
        }).when(repository).save(any());

        service.register(OWNER, request);

        var order = org.mockito.Mockito.inOrder(repository, mapper);
        order.verify(repository).flush();
        ArgumentCaptor<List<Seat>> chunks = ArgumentCaptor.forClass(List.class);
        order.verify(mapper, org.mockito.Mockito.times(3)).insertSeats(eq(LAYOUT), chunks.capture());
        assertThat(chunks.getAllValues()).extracting(List::size).containsExactly(1000, 1000, 500);
        verify(mapper).insertObjects(eq(LAYOUT), anyList());
        verify(repository, never()).save(org.mockito.ArgumentMatchers.isA(com.popcon.ticketing.domain.RegistrationSeat.class));
        verify(repository, never()).save(org.mockito.ArgumentMatchers.isA(com.popcon.ticketing.domain.RegistrationObject.class));
    }
}
