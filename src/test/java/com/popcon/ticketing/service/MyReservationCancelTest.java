package com.popcon.ticketing.service;

import com.popcon.notification.service.ActivityNotifier;
import com.popcon.ticketing.dto.AfterSaleDtos.CancelResult;
import com.popcon.ticketing.mapper.MyReservationMapper;
import com.popcon.ticketing.mapper.MyReservationMapper.CancelItem;
import com.popcon.ticketing.mapper.MyReservationMapper.ReservationRow;
import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketTransferMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * [T-10] BBC-4: 빈 좌석 목록으로 취소하면 전체 취소가 아니라 400 (null·본문 없음만 전체 취소).
 * [N-03] BBF-19: 좌석 예매 취소도 BOOKING_CANCELLED 알림을 남긴다 (커밋 후).
 * [T-21] BBC-3: 받는 분 아이디가 비면 404가 아니라 400.
 */
class MyReservationCancelTest {
    private static final long MEMBER = 3L;
    private static final long RESERVATION = 1261L;
    private static final long EVENT = 7L;

    private MyReservationMapper mapper;
    private TicketingBookingMapper booking;
    private ActivityNotifier notifier;
    private MyReservationService service;

    @BeforeEach
    void setUp() {
        mapper = mock(MyReservationMapper.class);
        booking = mock(TicketingBookingMapper.class);
        notifier = mock(ActivityNotifier.class);
        service = new MyReservationService(mapper, booking, mock(TicketMapper.class), mock(SeatReturnService.class),
                notifier);
        when(booking.lockReservation(RESERVATION))
                .thenReturn(new LockedReservation(RESERVATION, MEMBER, EVENT, "CONFIRMED", 30000));
        LocalDateTime now = LocalDateTime.now();
        when(mapper.findOne(RESERVATION)).thenReturn(new ReservationRow(RESERVATION, EVENT, 26L, "공연", "홀",
                now.plusDays(5), "CONFIRMED", 30000, now.minusDays(3), null));
        when(mapper.findPaymentIdForReservation(RESERVATION)).thenReturn(55L);
    }

    @Test
    void 빈_목록은_전체_취소가_아니라_400이고_아무것도_바꾸지_않는다() {
        assertThatThrownBy(() -> service.cancel(MEMBER, RESERVATION, List.of()))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> service.cancel(MEMBER, RESERVATION, new ArrayList<>(Arrays.asList(1L, null))))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(booking, never()).lockReservation(anyLong());
        verify(mapper, never()).insertRefund(anyLong(), anyString(), anyInt(), anyInt(), any(), any());
        verify(mapper, never()).cancelItems(any());
    }

    @Test
    void 목록이_없으면_확정_좌석_전체를_취소하고_환불_금액과_함께_알린다() {
        when(mapper.findConfirmedItemIds(RESERVATION)).thenReturn(List.of(11L, 12L), List.of());
        when(mapper.lockItemsForCancel(RESERVATION, List.of(11L, 12L))).thenReturn(List.of(
                new CancelItem(11L, 101L, 10000, "CONFIRMED", 1L, "ISSUED"),
                new CancelItem(12L, 102L, 10000, "CONFIRMED", 2L, "ISSUED")));

        CancelResult result = service.cancel(MEMBER, RESERVATION, null);

        assertThat(result.reservationStatus()).isEqualTo("CANCELLED");
        verify(notifier).bookingCancelled(MEMBER, EVENT, 2, result.refundAmount());
    }

    @Test
    void 일부_취소도_고른_좌석_수만큼_알린다() {
        when(mapper.lockItemsForCancel(RESERVATION, List.of(12L))).thenReturn(List.of(
                new CancelItem(12L, 102L, 10000, "CONFIRMED", 2L, "ISSUED")));
        when(mapper.findConfirmedItemIds(RESERVATION)).thenReturn(List.of(11L));

        CancelResult result = service.cancel(MEMBER, RESERVATION, List.of(12L));

        assertThat(result.reservationStatus()).isEqualTo("CONFIRMED");
        verify(notifier).bookingCancelled(MEMBER, EVENT, 1, result.refundAmount());
    }

    /** BBF-17: 기한이 지났는지와 지금 취소할 때의 수수료 비율을 서버 시각으로 내려준다 */
    @Test
    void 예매_내역은_취소_양도_기한이_지났는지와_수수료_비율을_알려_준다() {
        LocalDateTime now = LocalDateTime.now(com.popcon.common.constant.Policy.ZONE);
        ReservationRow started = new ReservationRow(1L, EVENT, 26L, "공연", "홀", now.minusMinutes(10), "CONFIRMED",
                10000, now.minusDays(3), null);
        ReservationRow later = new ReservationRow(2L, EVENT, 26L, "공연", "홀", now.plusDays(5), "CONFIRMED",
                10000, now, null);
        when(mapper.countMine(MEMBER)).thenReturn(2L);
        when(mapper.findMine(eq(MEMBER), anyInt(), anyInt())).thenReturn(List.of(started, later));

        var content = service.list(MEMBER, new com.popcon.common.dto.PageRequest()).getContent();

        assertThat(content.get(0).cancelClosed()).isTrue();
        assertThat(content.get(0).transferClosed()).isTrue();
        assertThat(content.get(1).cancelClosed()).isFalse();
        assertThat(content.get(1).transferClosed()).isFalse();
        // 예매 당일 취소는 수수료가 없다
        assertThat(content.get(1).cancelFeePercent()).isZero();
        assertThat(content.get(0).cancelFeePercent())
                .isEqualTo(com.popcon.common.constant.Policy.CANCEL_FEE_PERCENT_AFTER_BOOKING_DAY);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 받는_분_아이디가_비면_티켓을_잠그기_전에_400() {
        TicketMapper tickets = mock(TicketMapper.class);
        ObjectProvider<TicketingSaleHook> hooks = mock(ObjectProvider.class);
        TicketTransferService transfers = new TicketTransferService(mock(TicketTransferMapper.class), tickets, booking,
                mapper, mock(TicketIssuer.class), hooks, notifier, mock(HoldingCountService.class));

        for (String blank : Arrays.asList(null, "", "   ")) {
            assertThatThrownBy(() -> transfers.create(MEMBER, 9L, blank))
                    .isInstanceOfSatisfying(BookingException.class,
                            e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
        verify(tickets, never()).lockTicket(anyLong());
    }
}
