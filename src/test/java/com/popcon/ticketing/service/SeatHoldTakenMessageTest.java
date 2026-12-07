package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingMember;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-06] BBC-5: 고를 수 없는 좌석은 내 예매 좌석·내가 잡아 둔 좌석·판매된 좌석·다른 분 선점 좌석을 나눠 안내한다 */
class SeatHoldTakenMessageTest {
    private static final long MEMBER = 3L;
    private static final long OTHER = 8L;
    private static final long EVENT = 7L;
    private static final long LAYOUT = 9L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 20, 0);
    private static final BookingTicketing TICKETING =
            new BookingTicketing(1L, EVENT, LAYOUT, NOW.minusHours(1), NOW.plusHours(1), 4, null, NOW.plusDays(3));

    private TicketingBookingMapper mapper;
    private SeatHoldWriter writer;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        mapper = mock(TicketingBookingMapper.class);
        ObjectProvider<TicketingSaleHook> hooks = mock(ObjectProvider.class);
        when(hooks.orderedStream()).thenAnswer(invocation -> Stream.empty());
        when(mapper.lockBookingMember(MEMBER)).thenReturn(new BookingMember(MEMBER, "ACTIVE", true));
        when(mapper.findReleasablePendingIds(MEMBER, EVENT)).thenReturn(List.of());
        writer = new SeatHoldWriter(mapper, mock(SeatReturnService.class), hooks);
    }

    private void seats(LockedSeat... seats) {
        when(mapper.lockSeats(anyLong(), any())).thenReturn(List.of(seats));
    }

    private static LockedSeat seat(long id, String status, Long holder) {
        return new LockedSeat(id, status, holder, holder == null ? null : NOW.plusMinutes(3), 10000);
    }

    @Test
    void 내가_예매한_좌석이면_내_좌석이라고_안내한다() {
        seats(seat(10L, "BOOKED", null));
        when(mapper.findMyConfirmedSeatIds(MEMBER, LAYOUT, List.of(10L))).thenReturn(List.of(10L));

        assertThatThrownBy(() -> writer.hold(TICKETING, MEMBER, List.of(10L), NOW))
                .isInstanceOf(SeatTakenException.class).hasMessage("이미 예매한 내 좌석이에요. 내 티켓에서 확인해 주세요.");
        verify(mapper, never()).insertReservation(any());
    }

    @Test
    void 다른_분에게_판매된_좌석이면_판매됐다고_안내한다() {
        seats(seat(10L, "BOOKED", null));
        when(mapper.findMyConfirmedSeatIds(MEMBER, LAYOUT, List.of(10L))).thenReturn(List.of());

        assertThatThrownBy(() -> writer.hold(TICKETING, MEMBER, List.of(10L), NOW))
                .isInstanceOf(SeatTakenException.class).hasMessage("이미 판매된 좌석이에요.");
    }

    @Test
    void 내가_잡아_둔_좌석이면_진행_중인_결제를_이어가라고_안내한다() {
        seats(seat(10L, "HOLD", MEMBER));

        assertThatThrownBy(() -> writer.hold(TICKETING, MEMBER, List.of(10L), NOW))
                .isInstanceOf(SeatTakenException.class).hasMessageStartingWith("이미 내가 잡아 둔 좌석이에요.");
    }

    @Test
    void 다른_분이_선점_중이면_예전_안내를_그대로_준다() {
        seats(seat(10L, "AVAILABLE", null), seat(11L, "HOLD", OTHER));

        assertThatThrownBy(() -> writer.hold(TICKETING, MEMBER, List.of(10L, 11L), NOW))
                .isInstanceOf(SeatTakenException.class).hasMessage("이미 다른 분이 선택한 좌석이에요.");
    }
}
