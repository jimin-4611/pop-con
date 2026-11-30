package com.popcon.ticketing.service;

import com.popcon.ticketing.domain.SeatPosition;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingMember;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import com.popcon.ticketing.repository.BookingGuardRepository;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-06] 좌석 경합: 잠금 중인 좌석은 기다리지 않고 409, 응답에 잡힌 좌석과 가까운 대체 좌석 */
class SeatHoldContentionTest {
    private static final long MEMBER = 3L;
    private static final long LAYOUT = 9L;
    private static final LocalDateTime NOW = LocalDateTime.now(com.popcon.common.constant.Policy.ZONE);
    private static final BookingTicketing TICKETING =
            new BookingTicketing(1L, 7L, LAYOUT, NOW.minusHours(1), NOW.plusHours(1), 4, null, NOW.plusDays(3));

    private TicketingBookingMapper mapper;
    private SeatHoldWriter writer;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        mapper = mock(TicketingBookingMapper.class);
        when(mapper.findBookingMember(MEMBER)).thenReturn(new BookingMember(MEMBER, "ACTIVE", true));
        ObjectProvider<TicketingSaleHook> hooks = mock(ObjectProvider.class);
        when(hooks.orderedStream()).thenAnswer(invocation -> Stream.empty());
        ObjectProvider<HoldingCountContributor> contributors = mock(ObjectProvider.class);
        when(contributors.orderedStream()).thenAnswer(invocation -> Stream.empty());
        writer = new SeatHoldWriter(mapper, mock(SeatReturnService.class), new HoldingCountService(mapper, contributors), hooks);
    }

    @Test
    void aSeatLockedByAnotherRequestFailsFastAsConflictWithoutCreatingAReservation() {
        when(mapper.lockSeats(LAYOUT, List.of(10L, 11L)))
                .thenThrow(new CannotAcquireLockException("Statement aborted because lock(s) could not be acquired immediately and NOWAIT is set."));

        assertThatThrownBy(() -> writer.hold(TICKETING, MEMBER, List.of(10L, 11L), NOW))
                .isInstanceOfSatisfying(SeatTakenException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.takenSeatIds()).containsExactly(10L, 11L);
                });
        verify(mapper, never()).insertReservation(any());
    }

    @Test
    void onlyTheSeatsThatAreNoLongerAvailableAreReportedAsTaken() {
        when(mapper.lockSeats(LAYOUT, List.of(10L, 11L))).thenReturn(List.of(
                new LockedSeat(10L, "AVAILABLE", null, null, 100),
                new LockedSeat(11L, "HOLD", 5L, NOW.plusMinutes(3), 100)));

        assertThatThrownBy(() -> writer.hold(TICKETING, MEMBER, List.of(10L, 11L), NOW))
                .isInstanceOfSatisfying(SeatTakenException.class, e -> assertThat(e.takenSeatIds()).containsExactly(11L));
    }

    @Test
    void otherDatabaseErrorsAreNotTurnedIntoConflicts() {
        when(mapper.lockSeats(LAYOUT, List.of(10L))).thenThrow(new org.springframework.dao.DataIntegrityViolationException("x"));

        assertThatThrownBy(() -> writer.hold(TICKETING, MEMBER, List.of(10L), NOW))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void theServiceAddsNearbySameRowSuggestionsToTheConflict() {
        TicketingWaitingRoomRepository waitingRoom = mock(TicketingWaitingRoomRepository.class);
        when(waitingRoom.isAdmitted(eq(1L), eq(MEMBER), anyLong())).thenReturn(true);
        BookingGuardRepository guard = mock(BookingGuardRepository.class);
        when(guard.tryAcquireHoldRate(eq(MEMBER), anyLong())).thenReturn(true);
        SeatHoldWriter failingWriter = mock(SeatHoldWriter.class);
        when(failingWriter.hold(any(), eq(MEMBER), eq(List.of(105L, 106L)), any()))
                .thenThrow(new SeatTakenException("이미 다른 분이 선택한 좌석이에요.", List.of(106L)));
        when(mapper.findBookingTicketing(1L)).thenReturn(TICKETING);
        when(mapper.findSeatPositions(LAYOUT, List.of(105L, 106L)))
                .thenReturn(List.of(new SeatPosition(105L, 5, 1, 100), new SeatPosition(106L, 6, 1, 100)));
        when(mapper.findAvailableSeatsNear(eq(LAYOUT), eq(List.of(100)), anyDouble(), anyDouble(), anyInt()))
                .thenReturn(List.of(new SeatPosition(105L, 5, 1, 100), new SeatPosition(107L, 7, 1, 100),
                        new SeatPosition(108L, 8, 1, 100), new SeatPosition(201L, 1, 9, 100)));
        SeatHoldService service = new SeatHoldService(mapper, waitingRoom, guard, failingWriter);

        assertThatThrownBy(() -> service.hold(1L, MEMBER, List.of(106L, 105L)))
                .isInstanceOfSatisfying(SeatTakenException.class, e -> {
                    assertThat(e.takenSeatIds()).containsExactly(106L);
                    assertThat(e.suggestedSeatIds()).containsExactly(107L, 108L);
                });
        verify(mapper).findAvailableSeatsNear(eq(LAYOUT), anyList(), eq(1.0), eq(5.5), anyInt());
    }
}
