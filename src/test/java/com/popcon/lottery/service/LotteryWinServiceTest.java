package com.popcon.lottery.service;

import com.popcon.common.constant.Policy;
import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.EntryRow;
import com.popcon.lottery.mapper.LotteryMapper.LotteryRow;
import com.popcon.lottery.mapper.LotteryMapper.WinSeatRow;
import com.popcon.notification.service.NotificationService;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.SeatReturnService;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.service.OfferReservationWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.CannotAcquireLockException;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [L-04] 당첨 좌석 포기·결제 기한 초과 단위 테스트 */
class LotteryWinServiceTest {
    private static final long EVENT = 7L;
    private static final long LOTTERY = 3L;
    private static final long MEMBER = 100L;
    private static final long ENTRY = 55L;

    private LotteryMapper mapper;
    private WaitlistMapper saleMapper;
    private TicketingBookingMapper bookingMapper;
    private SeatReturnService seatReturn;
    private OfferReservationWriter writer;
    private LotteryWinService service;
    private final LocalDateTime now = LocalDateTime.now(Policy.ZONE);

    @BeforeEach
    void setUp() {
        mapper = mock(LotteryMapper.class);
        saleMapper = mock(WaitlistMapper.class);
        bookingMapper = mock(TicketingBookingMapper.class);
        seatReturn = mock(SeatReturnService.class);
        writer = mock(OfferReservationWriter.class);
        service = new LotteryWinService(mapper, saleMapper, bookingMapper, seatReturn, writer,
                mock(NotificationService.class));
        when(mapper.findEntry(ENTRY)).thenReturn(new EntryRow(ENTRY, LOTTERY, MEMBER, 1, "WON", now.minusMinutes(1),
                now.minusDays(1), now.minusDays(2)));
        when(mapper.findById(LOTTERY)).thenReturn(new LotteryRow(LOTTERY, EVENT, now.minusDays(5), now.minusDays(2),
                now.minusDays(1), 2, "DRAWN", now.minusDays(1)));
        when(saleMapper.findTicketingByEvent(EVENT)).thenReturn(new SaleTicketing(1L, EVENT, 9L, "콘서트", "APPROVED",
                now.minusDays(1), now.plusDays(1), 4, 99L, now.plusDays(10), null));
    }

    private WinSeatRow win(long winSeatId, long seatId, Long reservationId) {
        return new WinSeatRow(winSeatId, LOTTERY, ENTRY, MEMBER, seatId, "OFFERED", reservationId, now.minusMinutes(1));
    }

    /** 결제 기한이 남은 당첨 (구매 테스트용) */
    private void wonUntilTomorrow() {
        when(mapper.findEntry(ENTRY)).thenReturn(new EntryRow(ENTRY, LOTTERY, MEMBER, 1, "WON", now.plusDays(1),
                now.minusDays(1), now.minusDays(2)));
    }

    @Test
    void 구매는_당첨_좌석에_붙은_예매를_좌석보다_먼저_잠근다() {
        wonUntilTomorrow();
        List<WinSeatRow> wins = List.of(win(1, 11, 900L));
        when(mapper.findWinSeatsByEntry(ENTRY)).thenReturn(wins);
        when(mapper.lockActiveWinSeats(ENTRY)).thenReturn(wins);
        when(saleMapper.findReservationStatus(900L)).thenReturn("PENDING");

        service.purchase(MEMBER, ENTRY);

        InOrder order = inOrder(bookingMapper, mapper, saleMapper);
        order.verify(saleMapper).findReservationStatus(900L);
        order.verify(bookingMapper).lockSeatsByIds(List.of(11L));
        order.verify(mapper).lockActiveWinSeats(ENTRY);
        verify(saleMapper, never()).lockReservationStatusNowait(anyLong());
        verify(writer).response(eq(900L), any(), any(), any());
    }

    @Test
    void 구매가_미리_본_뒤_동시_구매가_만든_예매는_기다리지_않고_잠가_그_예매를_돌려준다() {
        wonUntilTomorrow();
        when(mapper.findWinSeatsByEntry(ENTRY)).thenReturn(List.of(win(1, 11, null)));
        when(mapper.lockActiveWinSeats(ENTRY)).thenReturn(List.of(win(1, 11, 900L)));
        when(saleMapper.lockReservationStatusNowait(900L)).thenReturn("PENDING");

        service.purchase(MEMBER, ENTRY);

        verify(writer, never()).create(anyLong(), any(), anyList(), any());
        verify(writer).response(eq(900L), any(), any(), any());
        verify(saleMapper, never()).findReservationStatus(900L);
    }

    @Test
    void 구매가_미리_본_뒤_생긴_예매를_다른_트랜잭션이_잡고_있으면_상태가_바뀐_것으로_거절한다() {
        wonUntilTomorrow();
        when(mapper.findWinSeatsByEntry(ENTRY)).thenReturn(List.of(win(1, 11, null)));
        when(mapper.lockActiveWinSeats(ENTRY)).thenReturn(List.of(win(1, 11, 900L)));
        when(saleMapper.lockReservationStatusNowait(900L)).thenThrow(new CannotAcquireLockException("NOWAIT"));

        assertThatThrownBy(() -> service.purchase(MEMBER, ENTRY)).isInstanceOf(BookingException.class)
                .hasMessageContaining("상태가 바뀌었어요");
        verify(writer, never()).create(anyLong(), any(), anyList(), any());
        verify(mapper, never()).setWinSeatReservation(anyList(), anyLong());
    }

    @Test
    void 기한이_지나면_당첨_좌석을_끝내고_좌석을_반환한다() {
        List<WinSeatRow> wins = List.of(win(1, 11, null));
        when(mapper.findWinSeatsByEntry(ENTRY)).thenReturn(wins);
        when(mapper.lockActiveWinSeats(ENTRY)).thenReturn(wins);

        assertThat(service.expire(ENTRY, now)).isTrue();

        InOrder order = inOrder(bookingMapper, mapper, seatReturn);
        order.verify(bookingMapper).lockSeatsByIds(List.of(11L));
        order.verify(mapper).lockActiveWinSeats(ENTRY);
        order.verify(mapper).closeWinSeats(List.of(1L), "RETURNED");
        order.verify(mapper).updateEntryStatus(ENTRY, "WON", "FORFEITED");
        order.verify(seatReturn).returnHeldSeats(EVENT, List.of(11L), MEMBER);
    }

    @Test
    void 끝난_예매가_남은_당첨_좌석도_기한이_지나면_반환한다() {
        List<WinSeatRow> wins = List.of(win(1, 11, 900L));
        when(mapper.findWinSeatsByEntry(ENTRY)).thenReturn(wins);
        when(mapper.lockActiveWinSeats(ENTRY)).thenReturn(wins);
        when(saleMapper.findReservationStatus(900L)).thenReturn("EXPIRED");

        assertThat(service.expire(ENTRY, now)).isTrue();
        verify(mapper).closeWinSeats(List.of(1L), "RETURNED");
        verify(seatReturn).returnHeldSeats(EVENT, List.of(11L), MEMBER);
    }

    @Test
    void 결제를_시작한_예매가_있으면_기한_초과_정리를_선점_만료_쪽에_맡긴다() {
        when(mapper.findWinSeatsByEntry(ENTRY)).thenReturn(List.of(win(1, 11, 900L)));
        when(saleMapper.findReservationStatus(900L)).thenReturn("PENDING");

        assertThat(service.expire(ENTRY, now)).isFalse();
        verify(bookingMapper, never()).lockSeatsByIds(anyList());
        verify(seatReturn, never()).returnHeldSeats(anyLong(), anyList(), anyLong());
    }

    @Test
    void 기한_초과가_미리_본_뒤_결제_예매가_커밋됐으면_끝내지_않는다() {
        // peek(잠금 없는 조회)에는 예매가 없고, 좌석·당첨 좌석을 잠근 뒤에는 방금 만든 결제 전 예매가 보인다
        when(mapper.findWinSeatsByEntry(ENTRY)).thenReturn(List.of(win(1, 11, null)));
        when(mapper.lockActiveWinSeats(ENTRY)).thenReturn(List.of(win(1, 11, 900L)));
        when(saleMapper.findReservationStatus(900L)).thenReturn("PENDING");

        assertThat(service.expire(ENTRY, now)).isFalse();

        verify(mapper, never()).closeWinSeats(anyList(), anyString());
        verify(mapper, never()).updateEntryStatus(anyLong(), anyString(), anyString());
        verify(seatReturn, never()).returnHeldSeats(anyLong(), anyList(), anyLong());
        // 좌석을 쥔 채 예매를 잠그지 않는다 (잠금 순서: 예매 → 좌석)
        verify(saleMapper, never()).findReservationStatus(900L);
        verify(bookingMapper, never()).lockReservation(anyLong());
    }

    @Test
    void 포기가_미리_본_뒤_결제_예매가_커밋됐으면_상태가_바뀐_것으로_거절한다() {
        when(mapper.findWinSeatsByEntry(ENTRY)).thenReturn(List.of(win(1, 11, null)));
        when(mapper.lockActiveWinSeats(ENTRY)).thenReturn(List.of(win(1, 11, 900L)));
        when(saleMapper.findReservationStatus(900L)).thenReturn("PENDING");
        when(bookingMapper.isPaymentInProgress(900L)).thenReturn(true);

        assertThatThrownBy(() -> service.forfeit(MEMBER, ENTRY)).isInstanceOf(BookingException.class)
                .hasMessageContaining("상태가 바뀌었어요");

        verify(mapper, never()).closeWinSeats(anyList(), anyString());
        verify(seatReturn, never()).returnHeldSeats(anyLong(), anyList(), anyLong());
        verify(bookingMapper, never()).updateReservationStatus(anyLong(), anyString(), anyString());
    }

    @Test
    void 결제가_진행_중이면_포기할_수_없다() {
        when(mapper.findWinSeatsByEntry(ENTRY)).thenReturn(List.of(win(1, 11, 900L)));
        when(saleMapper.findReservationStatus(900L)).thenReturn("PENDING");
        when(bookingMapper.isPaymentInProgress(900L)).thenReturn(true);

        assertThatThrownBy(() -> service.forfeit(MEMBER, ENTRY)).isInstanceOf(BookingException.class)
                .hasMessageContaining("결제가 진행 중");
        verify(seatReturn, never()).returnHeldSeats(anyLong(), anyList(), anyLong());
    }

    @Test
    void 결제가_시작되지_않은_예매가_있으면_포기할_때_예매를_먼저_잠그고_끝낸_뒤_취소한다() {
        List<WinSeatRow> wins = List.of(win(1, 11, 900L));
        when(mapper.findWinSeatsByEntry(ENTRY)).thenReturn(wins);
        when(mapper.lockActiveWinSeats(ENTRY)).thenReturn(wins);
        when(saleMapper.findReservationStatus(900L)).thenReturn("PENDING");

        service.forfeit(MEMBER, ENTRY);

        InOrder order = inOrder(bookingMapper, mapper, seatReturn);
        order.verify(bookingMapper).lockReservation(900L);
        order.verify(bookingMapper).lockSeatsByIds(List.of(11L));
        order.verify(mapper).lockActiveWinSeats(ENTRY);
        order.verify(mapper).closeWinSeats(List.of(1L), "RETURNED");
        order.verify(seatReturn).returnHeldSeats(EVENT, List.of(11L), MEMBER);
        order.verify(bookingMapper).updateReservationStatus(900L, "PENDING", "CANCELLED");
        verify(mapper).updateEntryStatus(eq(ENTRY), eq("WON"), eq("FORFEITED"));
    }
}
