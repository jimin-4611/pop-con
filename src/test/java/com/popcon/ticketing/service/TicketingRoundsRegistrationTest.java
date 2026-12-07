package com.popcon.ticketing.service;

import com.popcon.ticketing.dto.TicketingEditDtos.UpdateRequest;
import com.popcon.ticketing.dto.TicketingRegistrationRequest;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Category;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Facility;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Round;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Seat;
import com.popcon.ticketing.mapper.TicketingEditMapper;
import com.popcon.ticketing.mapper.TicketingEditMapper.EditTarget;
import com.popcon.ticketing.mapper.TicketingEditMapper.NewLayout;
import com.popcon.ticketing.mapper.TicketingEditMapper.NewRoundEvent;
import com.popcon.ticketing.mapper.TicketingEditMapper.NewTicketing;
import com.popcon.ticketing.mapper.TicketingEditMapper.RoundRow;
import com.popcon.ticketing.repository.TicketingRegistrationRepository;
import com.popcon.ticketing.service.TicketingRegistrationService.EditRejected;
import com.popcon.ticketing.service.TicketingRegistrationService.EditRejection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [P][T] 회차별 판매: 회차 검증·번호 매기기·판매 마감·회차 배치도 복사, 회차 묶음 수정 */
class TicketingRoundsRegistrationTest {
    private static final long OWNER = 5L;
    private static final long HEAD_EVENT = 20L;
    private static final long HEAD_TICKETING = 30L;
    private static final long HEAD_LAYOUT = 10L;
    private static final long VENUE = 40L;
    private static final LocalDate DAY = LocalDate.of(2027, 3, 10);
    private static final LocalDateTime OPENS = LocalDateTime.of(2027, 3, 1, 20, 0);
    private static final LocalDateTime CLOSES = LocalDateTime.of(2027, 3, 11, 18, 0);
    /** 등록 검사(지난 회차·마감)의 기준 시각 */
    private static final java.time.Clock NOW = java.time.Clock.fixed(
            LocalDateTime.of(2027, 2, 20, 9, 0).atZone(com.popcon.common.constant.Policy.ZONE).toInstant(),
            com.popcon.common.constant.Policy.ZONE);

    private TicketingRegistrationRepository repository;
    private TicketingEditMapper mapper;
    private TicketingRegistrationService service;

    @BeforeEach
    void setUp() {
        repository = mock(TicketingRegistrationRepository.class);
        mapper = mock(TicketingEditMapper.class);
        service = new TicketingRegistrationService(repository, mapper, mock(ApplicationEventPublisher.class),
                new com.popcon.event.service.EventExtrasWriter(mock(com.popcon.event.mapper.EventExtrasMapper.class)),
                new com.popcon.event.service.AddressRegionResolver(mock(com.popcon.event.mapper.AddressRegionMapper.class)), NOW);
        when(repository.isActiveOrganizer(OWNER)).thenReturn(true);
        doAnswer(invocation -> {
            Object entity = invocation.getArgument(0);
            Field id = entity.getClass().getDeclaredField("id");
            id.setAccessible(true);
            id.set(entity, switch (entity.getClass().getSimpleName()) {
                case "RegistrationLayout" -> HEAD_LAYOUT;
                case "RegistrationEvent" -> HEAD_EVENT;
                default -> VENUE;
            });
            return null;
        }).when(repository).save(any());
        AtomicLong ids = new AtomicLong(100);
        AtomicLong ticketingIds = new AtomicLong(HEAD_TICKETING - 1);
        when(mapper.cloneLayout(any())).thenAnswer(i -> {
            i.<NewLayout>getArgument(0).layoutId = ids.incrementAndGet();
            return 1;
        });
        when(mapper.insertRoundEvent(any())).thenAnswer(i -> {
            i.<NewRoundEvent>getArgument(0).eventId = ids.incrementAndGet();
            return 1;
        });
        when(mapper.insertTicketing(any())).thenAnswer(i -> {
            // 첫 티켓팅은 대표(1회차)
            i.<NewTicketing>getArgument(0).ticketingId =
                    ticketingIds.incrementAndGet() == HEAD_TICKETING ? HEAD_TICKETING : ids.incrementAndGet();
            return 1;
        });
        when(mapper.updateVenue(anyLong(), anyLong(), any(), any(), any(), any())).thenReturn(1);
        when(mapper.updateEvent(anyLong(), anyLong(), any(), anyList())).thenReturn(1);
    }

    private static Round round(int dayOffset, int startHour) {
        return new Round(DAY.plusDays(dayOffset), LocalTime.of(startHour, 0), LocalTime.of(startHour + 2, 0));
    }

    private static TicketingRegistrationRequest request(List<Round> rounds) {
        return new TicketingRegistrationRequest("회차 공연", Category.PERFORMANCE, "설명", "", "공연장", "서울시 주소",
                DAY, DAY.plusDays(2), OPENS, CLOSES, 2, 4, 2,
                List.of(new Seat("R석 1열 1번", 1, 2, 50000), new Seat("R석 1열 2번", 2, 2, 50000)),
                List.of(new Facility("무대", "STAGE", 1, 1, 4, 1)), null, rounds);
    }

    private static String messageOf(List<Round> rounds) {
        try {
            TicketingRegistrationService.validRounds(request(rounds));
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        throw new AssertionError("회차가 거절되지 않았다");
    }

    @Test
    void 회차는_행사_기간_안_시작보다_늦은_종료_중복_없음_오픈_뒤_시작_30개_이하만_받는다() {
        assertThat(messageOf(List.of(round(5, 19)))).isEqualTo("회차 날짜는 행사 기간 안에서 선택하세요.");
        assertThat(messageOf(List.of(new Round(DAY, LocalTime.of(19, 0), LocalTime.of(19, 0)))))
                .isEqualTo("회차의 종료 시각은 시작보다 늦어야 해요.");
        assertThat(messageOf(List.of(round(0, 19), round(0, 19)))).isEqualTo("같은 날짜·시작 시각의 회차가 겹쳐요.");
        assertThat(messageOf(List.of())).isEqualTo("공연 회차를 1개 이상 추가하세요.");
        var beforeOpen = new TicketingRegistrationRequest("회차 공연", Category.PERFORMANCE, "설명", "", "공연장", "주소",
                DAY, DAY.plusDays(2), LocalDateTime.of(2027, 3, 10, 19, 0), CLOSES, 2, 4, 2,
                List.of(new Seat("R석 1열 1번", 1, 2, 50000)), List.of(), null, List.of(round(0, 19)));
        assertThatThrownBy(() -> TicketingRegistrationService.validRounds(beforeOpen))
                .hasMessage("티켓 오픈 시각은 모든 회차 시작보다 빨라야 해요.");
        List<Round> many = IntStream.range(0, 31).mapToObj(i -> new Round(DAY, LocalTime.of(0, i), LocalTime.of(23, 0))).toList();
        assertThat(messageOf(many)).isEqualTo("회차는 30개까지 등록할 수 있어요.");
        // [P] rounds를 빼고 보내도 빈 목록과 같이 거절한다 (BBE-7)
        assertThat(messageOf(null)).isEqualTo("공연 회차를 1개 이상 추가하세요.");
    }

    @Test
    void 등록하면_시작_순으로_회차를_매기고_2회차부터_대표_배치도를_복사하며_판매는_회차_시작에_끝난다() {
        var result = service.register(OWNER, request(List.of(round(2, 19), round(0, 19), round(1, 14))));

        assertThat(result.eventId()).isEqualTo(HEAD_EVENT);
        assertThat(result.ticketingId()).isEqualTo(HEAD_TICKETING);
        assertThat(result.roundCount()).isEqualTo(3);
        ArgumentCaptor<NewTicketing> ticketings = ArgumentCaptor.forClass(NewTicketing.class);
        verify(mapper, times(3)).insertTicketing(ticketings.capture());
        NewTicketing head = ticketings.getAllValues().get(0);
        assertThat(head.eventId).isEqualTo(HEAD_EVENT);
        assertThat(head.layoutId).isEqualTo(HEAD_LAYOUT);
        assertThat(head.showStartsAt).isEqualTo(DAY.atTime(19, 0));
        assertThat(head.showEndsAt).isEqualTo(DAY.atTime(21, 0));
        assertThat(head.closesAt).as("1회차는 회차 시작에 판매 종료").isEqualTo(DAY.atTime(19, 0));

        InOrder order = inOrder(repository, mapper);
        order.verify(repository).save(org.mockito.ArgumentMatchers.isA(com.popcon.ticketing.domain.RegistrationEvent.class));
        order.verify(repository).flush();
        order.verify(mapper).insertTicketing(head);
        order.verify(mapper).insertSchedule(HEAD_EVENT, HEAD_TICKETING, 1, DAY.atTime(19, 0), DAY.atTime(21, 0));

        ArgumentCaptor<NewLayout> layouts = ArgumentCaptor.forClass(NewLayout.class);
        verify(mapper, times(2)).cloneLayout(layouts.capture());
        assertThat(layouts.getAllValues()).allMatch(layout -> layout.fromLayoutId == HEAD_LAYOUT);
        for (NewLayout layout : layouts.getAllValues()) {
            verify(mapper).cloneSeats(HEAD_LAYOUT, layout.layoutId);
            verify(mapper).cloneObjects(HEAD_LAYOUT, layout.layoutId);
        }
        ArgumentCaptor<NewRoundEvent> events = ArgumentCaptor.forClass(NewRoundEvent.class);
        verify(mapper, times(2)).insertRoundEvent(events.capture());
        assertThat(events.getAllValues()).extracting(e -> e.date).containsExactly(DAY.plusDays(1), DAY.plusDays(2));
        assertThat(events.getAllValues()).allMatch(e -> e.headEventId == HEAD_EVENT);

        NewTicketing second = ticketings.getAllValues().get(1);
        NewTicketing third = ticketings.getAllValues().get(2);
        assertThat(second.showStartsAt).isEqualTo(DAY.plusDays(1).atTime(14, 0));
        assertThat(second.closesAt).as("회차 시작이 공통 마감보다 이르면 회차 시작").isEqualTo(DAY.plusDays(1).atTime(14, 0));
        assertThat(third.showStartsAt).isEqualTo(DAY.plusDays(2).atTime(19, 0));
        assertThat(third.closesAt).as("공통 마감이 더 이르면 공통 마감").isEqualTo(CLOSES);
        assertThat(List.of(second, third)).allMatch(t -> t.opensAt.equals(OPENS) && t.maxPerMember == 2);
        verify(mapper).insertSchedule(HEAD_EVENT, second.ticketingId, 2, DAY.plusDays(1).atTime(14, 0),
                DAY.plusDays(1).atTime(16, 0));
        verify(mapper).insertSchedule(HEAD_EVENT, third.ticketingId, 3, DAY.plusDays(2).atTime(19, 0),
                DAY.plusDays(2).atTime(21, 0));
    }

    @Test
    void 회차_없이_등록하면_거절한다() {
        assertThatThrownBy(() -> service.register(OWNER, request(null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("공연 회차를 1개 이상 추가하세요.");
        verify(repository, never()).save(any());
        verify(mapper, never()).insertTicketing(any());
    }

    @Test
    void 처음부터_팔_수_없는_행사는_등록하지_않는다() {
        // 기준 시각 2027-02-20 09:00
        var pastRound = new TicketingRegistrationRequest("회차 공연", Category.PERFORMANCE, "설명", "", "공연장", "서울시 주소",
                LocalDate.of(2027, 2, 19), DAY, LocalDateTime.of(2027, 2, 1, 10, 0), CLOSES, 2, 4, 2,
                List.of(new Seat("R석 1열 1번", 1, 2, 50000)), List.of(), null,
                List.of(new Round(LocalDate.of(2027, 2, 19), LocalTime.of(19, 0), LocalTime.of(21, 0)), round(0, 19)));
        assertThatThrownBy(() -> service.register(OWNER, pastRound)).hasMessageContaining("이미 시작한 회차");

        var closed = new TicketingRegistrationRequest("회차 공연", Category.PERFORMANCE, "설명", "", "공연장", "서울시 주소",
                DAY, DAY.plusDays(2), LocalDateTime.of(2027, 2, 1, 10, 0), LocalDateTime.of(2027, 2, 20, 8, 0), 2, 4, 2,
                List.of(new Seat("R석 1열 1번", 1, 2, 50000)), List.of(), null, List.of(round(0, 19)));
        assertThatThrownBy(() -> service.register(OWNER, closed)).hasMessageContaining("판매 종료 시각이 이미 지났어요");

        var ended = new TicketingRegistrationRequest("회차 공연", Category.PERFORMANCE, "설명", "", "공연장", "서울시 주소",
                LocalDate.of(2027, 2, 10), LocalDate.of(2027, 2, 19), LocalDateTime.of(2027, 2, 1, 10, 0), CLOSES, 2, 4, 2,
                List.of(new Seat("R석 1열 1번", 1, 2, 50000)), List.of(), null,
                List.of(new Round(LocalDate.of(2027, 2, 19), LocalTime.of(19, 0), LocalTime.of(21, 0))));
        assertThatThrownBy(() -> service.register(OWNER, ended)).hasMessageContaining("행사 종료일이 이미 지났어요");
        verify(repository, never()).save(any());
    }

    @Test
    void DB에_넣을_수_없는_연도나_너무_먼_날짜는_저장_전에_거절한다() {
        for (LocalDateTime opens : List.of(LocalDateTime.of(-2026, 1, 1, 0, 0), LocalDateTime.of(1, 1, 1, 0, 0))) {
            var request = new TicketingRegistrationRequest("회차 공연", Category.PERFORMANCE, "설명", "", "공연장", "서울시 주소",
                    DAY, DAY.plusDays(2), opens, CLOSES, 2, 4, 2,
                    List.of(new Seat("R석 1열 1번", 1, 2, 50000)), List.of(), null, List.of(round(0, 19)));
            assertThatThrownBy(() -> service.register(OWNER, request)).as(opens.toString())
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("앞뒤 2년");
        }
        LocalDate far = LocalDate.of(10000, 1, 20);
        var farRequest = new TicketingRegistrationRequest("회차 공연", Category.PERFORMANCE, "설명", "", "공연장", "서울시 주소",
                far, far, OPENS, CLOSES, 2, 4, 2,
                List.of(new Seat("R석 1열 1번", 1, 2, 50000)), List.of(), null,
                List.of(new Round(far, LocalTime.of(19, 0), LocalTime.of(21, 0))));
        assertThatThrownBy(() -> service.register(OWNER, farRequest)).hasMessageContaining("앞뒤 2년");
        verify(repository, never()).save(any());
    }

    // ---- 회차 묶음 수정 ----

    private static final RoundRow FIRST = new RoundRow(1, HEAD_TICKETING, HEAD_EVENT, HEAD_LAYOUT,
            DAY.atTime(19, 0), DAY.atTime(21, 0));
    private static final RoundRow SECOND = new RoundRow(2, 31L, 21L, 9L, DAY.plusDays(1).atTime(19, 0),
            DAY.plusDays(1).atTime(21, 0));

    private void givenGroup(long anyTicketingId) {
        when(mapper.findTarget(anyTicketingId)).thenReturn(new EditTarget(HEAD_TICKETING, HEAD_EVENT, HEAD_LAYOUT,
                VENUE, OWNER, "APPROVED", null, "회차 공연", "PERFORMANCE", "설명", null, "공연장", "주소",
                DAY, DAY.plusDays(2), OPENS, CLOSES, 2, 3, null, 4, 2));
        when(mapper.findRounds(HEAD_EVENT)).thenReturn(List.of(FIRST, SECOND));
        when(mapper.bumpLayout(eq(HEAD_LAYOUT), eq(3), any(), anyInt(), anyInt(), any())).thenReturn(1);
    }

    @Test
    void 묶음을_고치면_대표_version으로_잠그고_모든_회차_좌석을_배치도_ID_순으로_잠근_뒤_회차를_다시_쓰고_더한다() {
        givenGroup(SECOND.ticketingId());
        when(mapper.findSeatIds(SECOND.layoutId())).thenReturn(List.of(901L, 902L));
        when(mapper.findSeatIds(HEAD_LAYOUT)).thenReturn(List.of(1001L));
        when(mapper.lockSeats(anyList())).thenReturn(List.of("AVAILABLE"));

        var result = service.update(OWNER, SECOND.ticketingId(),
                new UpdateRequest(3, request(List.of(round(0, 19), round(1, 15), round(2, 19)))));

        assertThat(result.ticketingId()).isEqualTo(HEAD_TICKETING);
        assertThat(result.version()).isEqualTo(4);
        InOrder order = inOrder(mapper);
        order.verify(mapper).bumpLayout(eq(HEAD_LAYOUT), eq(3), any(), anyInt(), anyInt(), any());
        order.verify(mapper).copyLayoutFrom(HEAD_LAYOUT, SECOND.layoutId());
        order.verify(mapper).lockSeats(List.of(901L, 902L));
        order.verify(mapper).lockSeats(List.of(1001L));
        order.verify(mapper).hasSaleTrace(SECOND.eventId(), SECOND.layoutId());
        order.verify(mapper).updateEvent(eq(HEAD_EVENT), eq(OWNER), any(), anyList());
        order.verify(mapper).deleteSchedules(HEAD_EVENT);
        order.verify(mapper).copyRoundEvent(HEAD_EVENT, SECOND.eventId(), DAY.plusDays(1));

        verify(mapper).updateRoundTicketing(HEAD_TICKETING, OPENS, DAY.atTime(19, 0), 2, DAY.atTime(19, 0),
                DAY.atTime(21, 0));
        verify(mapper).updateRoundTicketing(SECOND.ticketingId(), OPENS, DAY.plusDays(1).atTime(15, 0), 2,
                DAY.plusDays(1).atTime(15, 0),
                DAY.plusDays(1).atTime(17, 0));
        verify(mapper).cloneSeats(HEAD_LAYOUT, SECOND.layoutId());
        verify(mapper, times(1)).cloneLayout(any());
        verify(mapper).insertSchedule(eq(HEAD_EVENT), anyLong(), eq(3), eq(DAY.plusDays(2).atTime(19, 0)), any());
        verify(mapper, never()).deleteLayout(anyLong());
    }

    @Test
    void 회차를_줄이면_뒤_회차를_FK_순서대로_지운다() {
        givenGroup(HEAD_TICKETING);

        service.update(OWNER, HEAD_TICKETING, new UpdateRequest(3, request(List.of(round(0, 19)))));

        InOrder order = inOrder(mapper);
        order.verify(mapper).deleteSchedules(HEAD_EVENT);
        order.verify(mapper).deleteTicketing(SECOND.ticketingId());
        // [P][L] 응모 없이 취소된 추첨이 남아 있어도 회차 행사를 지울 수 있게 먼저 지운다 (BBE-5)
        order.verify(mapper).deleteEmptyCancelledLottery(SECOND.eventId());
        order.verify(mapper).deleteRoundEvent(HEAD_EVENT, SECOND.eventId());
        order.verify(mapper).deleteSeats(SECOND.layoutId());
        order.verify(mapper).deleteObjects(SECOND.layoutId());
        order.verify(mapper).deleteLayout(SECOND.layoutId());
        verify(mapper, never()).copyRoundEvent(anyLong(), anyLong(), any());
    }

    @Test
    void 한_회차라도_판매_흔적이_있으면_묶음_전체를_고치지_않는다() {
        givenGroup(HEAD_TICKETING);
        when(mapper.hasSaleTrace(SECOND.eventId(), SECOND.layoutId())).thenReturn(true);

        assertThat(service.detail(OWNER, HEAD_TICKETING).editable()).isFalse();
        assertThat(service.detail(OWNER, HEAD_TICKETING).rounds()).extracting(r -> r.ticketingId())
                .containsExactly(HEAD_TICKETING, SECOND.ticketingId());
        assertThatThrownBy(() -> service.update(OWNER, HEAD_TICKETING,
                new UpdateRequest(3, request(List.of(round(0, 19), round(1, 19))))))
                .isInstanceOfSatisfying(EditRejected.class,
                        e -> assertThat(e.rejection()).isEqualTo(EditRejection.SALES_STARTED));
        verify(mapper, never()).updateEvent(anyLong(), anyLong(), any(), anyList());
        verify(mapper, never()).deleteSchedules(anyLong());
    }

    @Test
    void 잠근_좌석이_그새_선점됐으면_묶음을_고치지_않는다() {
        givenGroup(HEAD_TICKETING);
        when(mapper.findSeatIds(SECOND.layoutId())).thenReturn(List.of(901L));
        when(mapper.lockSeats(List.of(901L))).thenReturn(List.of("HOLD"));

        assertThatThrownBy(() -> service.update(OWNER, HEAD_TICKETING,
                new UpdateRequest(3, request(List.of(round(0, 19), round(1, 19))))))
                .isInstanceOfSatisfying(EditRejected.class,
                        e -> assertThat(e.rejection()).isEqualTo(EditRejection.SALES_STARTED));
        verify(mapper, never()).deleteSeats(anyLong());
    }

    @Test
    void 회차가_있는_행사를_회차_없이_고치면_거절한다() {
        givenGroup(HEAD_TICKETING);

        assertThatThrownBy(() -> service.update(OWNER, HEAD_TICKETING, new UpdateRequest(3, request(null))))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("공연 회차를 1개 이상 추가하세요.");
        verify(mapper, never()).bumpLayout(anyLong(), anyInt(), any(), anyInt(), anyInt(), any());
    }
}
