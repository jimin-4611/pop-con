package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-13][W-03] 좌석 반환 훅 단위 테스트 */
class SeatReturnServiceTest {

    private static final long EVENT = 7L;
    private static final long MEMBER = 3L;
    private static final LocalDateTime EXPIRES = LocalDateTime.of(2026, 12, 1, 10, 0);

    private TicketingBookingMapper mapper;
    private final List<SeatReturnListener> registered = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mapper = mock(TicketingBookingMapper.class);
        registered.clear();
    }

    @SuppressWarnings("unchecked")
    private SeatReturnService service() {
        ObjectProvider<SeatReturnListener> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(invocation -> registered.stream());
        return new SeatReturnService(mapper, provider);
    }

    private static LockedSeat held(long seatId, long memberId) {
        return new LockedSeat(seatId, "HOLD", memberId, EXPIRES, 10000);
    }

    private static LockedSeat booked(long seatId) {
        return new LockedSeat(seatId, "BOOKED", null, null, 10000);
    }

    @Test
    void 리스너가_없으면_예전처럼_바로_반환하고_좌석을_다시_조회하지_않는다() {
        when(mapper.releaseSeats(List.of(1L, 2L), MEMBER)).thenReturn(2);

        assertThat(service().returnHeldSeats(EVENT, List.of(1L, 2L), MEMBER)).isEqualTo(2);

        verify(mapper).releaseSeats(List.of(1L, 2L), MEMBER);
        verify(mapper, never()).lockSeatsByIds(anyList());
    }

    @Test
    void 리스너가_없을_때_판매_좌석_반환도_그대로() {
        when(mapper.returnBookedSeats(List.of(5L))).thenReturn(1);

        assertThat(service().returnBookedSeats(EVENT, List.of(5L))).isEqualTo(1);

        verify(mapper, never()).lockSeatsByIds(anyList());
    }

    @Test
    void 빈_목록이면_아무것도_하지_않는다() {
        registered.add((eventId, seatIds) -> { throw new AssertionError("불리면 안 됨"); });

        assertThat(service().returnHeldSeats(EVENT, List.of(), MEMBER)).isZero();
        assertThat(service().returnBookedSeats(EVENT, List.of())).isZero();
        verify(mapper, never()).releaseSeats(anyList(), anyLong());
        verify(mapper, never()).returnBookedSeats(anyList());
    }

    @Test
    void 리스너가_가져간_좌석은_AVAILABLE로_바꾸지_않는다() {
        when(mapper.lockSeatsByIds(List.of(1L, 2L, 3L)))
                .thenReturn(List.of(held(1L, MEMBER), held(2L, MEMBER), held(3L, MEMBER)));
        List<List<Long>> offered = new ArrayList<>();
        registered.add((eventId, seatIds) -> {
            assertThat(eventId).isEqualTo(EVENT);
            offered.add(seatIds);
            return List.of(2L);
        });
        when(mapper.releaseSeats(List.of(1L, 3L), MEMBER)).thenReturn(2);

        assertThat(service().returnHeldSeats(EVENT, List.of(1L, 2L, 3L), MEMBER)).isEqualTo(2);

        assertThat(offered).containsExactly(List.of(1L, 2L, 3L));
        verify(mapper).releaseSeats(List.of(1L, 3L), MEMBER);
    }

    @Test
    void 리스너가_전부_가져가면_반환_SQL을_부르지_않는다() {
        when(mapper.lockSeatsByIds(List.of(4L))).thenReturn(List.of(booked(4L)));
        registered.add((eventId, seatIds) -> seatIds);

        assertThat(service().returnBookedSeats(EVENT, List.of(4L))).isZero();

        verify(mapper, never()).returnBookedSeats(anyList());
    }

    @Test
    void 반환될_상태의_좌석만_리스너에_넘긴다() {
        // 1: 이 회원 선점(반환 대상), 2: 다른 회원 선점, 3: 이미 AVAILABLE
        when(mapper.lockSeatsByIds(List.of(1L, 2L, 3L))).thenReturn(List.of(
                held(1L, MEMBER), held(2L, 99L), new LockedSeat(3L, "AVAILABLE", null, null, 10000)));
        List<List<Long>> offered = new ArrayList<>();
        registered.add((eventId, seatIds) -> {
            offered.add(seatIds);
            return List.of();
        });
        when(mapper.releaseSeats(List.of(1L), MEMBER)).thenReturn(1);

        service().returnHeldSeats(EVENT, List.of(1L, 2L, 3L), MEMBER);

        assertThat(offered).containsExactly(List.of(1L));
        verify(mapper).releaseSeats(List.of(1L), MEMBER);
    }

    @Test
    void 판매_반환은_BOOKED_좌석만_넘긴다() {
        when(mapper.lockSeatsByIds(List.of(1L, 2L))).thenReturn(List.of(booked(1L), held(2L, MEMBER)));
        List<List<Long>> offered = new ArrayList<>();
        registered.add((eventId, seatIds) -> {
            offered.add(seatIds);
            return null;
        });

        service().returnBookedSeats(EVENT, List.of(1L, 2L));

        assertThat(offered).containsExactly(List.of(1L));
        verify(mapper).returnBookedSeats(List.of(1L));
    }

    @Test
    void 여러_리스너는_순서대로_남은_좌석만_받는다() {
        when(mapper.lockSeatsByIds(List.of(1L, 2L, 3L)))
                .thenReturn(List.of(booked(1L), booked(2L), booked(3L)));
        List<List<Long>> second = new ArrayList<>();
        registered.add((eventId, seatIds) -> List.of(1L));
        registered.add((eventId, seatIds) -> {
            second.add(seatIds);
            return List.of(3L);
        });

        service().returnBookedSeats(EVENT, List.of(1L, 2L, 3L));

        assertThat(second).containsExactly(List.of(2L, 3L));
        verify(mapper).returnBookedSeats(List.of(2L));
    }

    @Test
    void 넘기지_않은_좌석을_가져갔다고_해도_무시한다() {
        when(mapper.lockSeatsByIds(List.of(1L, 2L))).thenReturn(List.of(booked(1L), booked(2L)));
        registered.add((eventId, seatIds) -> List.of(2L, 999L));

        service().returnBookedSeats(EVENT, List.of(1L, 2L));

        verify(mapper).returnBookedSeats(List.of(1L));
        verify(mapper, never()).releaseSeats(any(), eq(MEMBER));
    }
}
