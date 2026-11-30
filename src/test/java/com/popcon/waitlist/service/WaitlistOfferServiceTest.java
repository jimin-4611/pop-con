package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.notification.service.NotificationService;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.SeatReturnService;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.OfferRow;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.mapper.WaitlistMapper.WaitlistRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [W-04][W-07] 구매권 구매·포기·만료·확정 후처리 단위 테스트 */
class WaitlistOfferServiceTest {
    private static final long EVENT = 7L;
    private static final long MEMBER = 100L;
    private static final long WAITLIST = 55L;

    private WaitlistMapper mapper;
    private TicketingBookingMapper bookingMapper;
    private SeatReturnService seatReturn;
    private OfferExpirySanction sanction;
    private OfferReservationWriter writer;
    private WaitlistOfferService service;
    private final LocalDateTime now = LocalDateTime.now(Policy.ZONE);

    @BeforeEach
    void setUp() {
        mapper = mock(WaitlistMapper.class);
        bookingMapper = mock(TicketingBookingMapper.class);
        seatReturn = mock(SeatReturnService.class);
        sanction = mock(OfferExpirySanction.class);
        writer = mock(OfferReservationWriter.class);
        service = new WaitlistOfferService(mapper, bookingMapper, seatReturn, sanction, mock(NotificationService.class),
                writer);
        when(mapper.findById(WAITLIST)).thenReturn(new WaitlistRow(WAITLIST, EVENT, MEMBER, 2, "OFFERED", now));
        when(mapper.findTicketingByEvent(EVENT)).thenReturn(new SaleTicketing(1L, EVENT, 9L, "뮤지컬", "APPROVED",
                now.minusDays(1), now.plusDays(1), 4, 99L, now.plusDays(10), null));
    }

    private OfferRow offer(long offerId, long seatId, LocalDateTime expiresAt, Long reservationId) {
        return new OfferRow(offerId, WAITLIST, EVENT, MEMBER, seatId, "OFFERED", expiresAt, 14, reservationId, now);
    }

    @Test
    void 구매하면_구매권_좌석으로_예매를_만들고_구매권에_예매를_남긴다() {
        List<OfferRow> offers = List.of(offer(1, 11, now.plusMinutes(20), null), offer(2, 12, now.plusMinutes(20), null));
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(offers);
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(offers);
        List<LockedSeat> seats = List.of(new LockedSeat(11, "HOLD", MEMBER, now.plusMinutes(20), 50000),
                new LockedSeat(12, "HOLD", MEMBER, now.plusMinutes(20), 50000));
        when(bookingMapper.lockSeatsByIds(List.of(11L, 12L))).thenReturn(seats);
        when(writer.create(eq(MEMBER), any(), eq(seats), any())).thenReturn(900L);
        HoldResponse response = new HoldResponse(900L, 100000, now.plusMinutes(20), now, List.of(11L, 12L), now, false);
        when(writer.response(eq(900L), eq(seats), any(), any())).thenReturn(response);

        assertThat(service.purchase(MEMBER, WAITLIST)).isEqualTo(response);
        InOrder order = inOrder(bookingMapper, mapper);
        order.verify(bookingMapper).lockSeatsByIds(List.of(11L, 12L));
        order.verify(mapper).lockActiveOffers(WAITLIST);
        verify(mapper).setOfferReservation(List.of(1L, 2L), 900L);
    }

    @Test
    void 이미_만든_결제_전_예매가_있으면_새로_만들지_않는다() {
        List<OfferRow> offers = List.of(offer(1, 11, now.plusMinutes(20), 900L));
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(offers);
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(offers);
        when(mapper.findReservationStatus(900L)).thenReturn("PENDING");

        service.purchase(MEMBER, WAITLIST);

        verify(writer, never()).create(anyLong(), any(), anyList(), any());
        verify(writer).response(eq(900L), any(), any(), any());
    }

    @Test
    void 남의_대기는_구매할_수_없다() {
        assertThatThrownBy(() -> service.purchase(200L, WAITLIST)).isInstanceOf(BookingException.class)
                .hasMessageContaining("찾을 수 없어요");
    }

    @Test
    void 포기하면_구매권을_끝낸_뒤_좌석을_반환한다() {
        List<OfferRow> offers = List.of(offer(1, 11, now.plusMinutes(20), null));
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(offers);
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(offers);

        service.decline(MEMBER, WAITLIST);

        InOrder order = inOrder(bookingMapper, mapper, seatReturn);
        order.verify(bookingMapper).lockSeatsByIds(List.of(11L));
        order.verify(mapper).lockActiveOffers(WAITLIST);
        order.verify(mapper).closeOffers(eq(List.of(1L)), eq("DECLINED"), any());
        order.verify(mapper).updateStatus(eq(WAITLIST), eq("OFFERED"), eq("CANCELLED"), any());
        order.verify(seatReturn).returnHeldSeats(EVENT, List.of(11L), MEMBER);
    }

    @Test
    void 결제가_진행_중이면_포기할_수_없다() {
        List<OfferRow> offers = List.of(offer(1, 11, now.plusMinutes(20), 900L));
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(offers);
        when(mapper.findReservationStatus(900L)).thenReturn("PENDING");
        when(bookingMapper.isPaymentInProgress(900L)).thenReturn(true);

        assertThatThrownBy(() -> service.decline(MEMBER, WAITLIST)).isInstanceOf(BookingException.class)
                .hasMessageContaining("결제가 진행 중");
        verify(seatReturn, never()).returnHeldSeats(anyLong(), anyList(), anyLong());
    }

    @Test
    void 만료되면_제재를_집계하고_좌석을_반환한다() {
        List<OfferRow> offers = List.of(offer(1, 11, now.minusMinutes(1), null));
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(offers);
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(offers);

        assertThat(service.expire(WAITLIST, now)).isTrue();
        verify(mapper).closeOffers(eq(List.of(1L)), eq("EXPIRED"), any());
        verify(seatReturn).returnHeldSeats(EVENT, List.of(11L), MEMBER);
        verify(sanction).afterExpiry(MEMBER, now);
    }

    @Test
    void 결제를_시작한_예매가_있으면_만료_정리를_선점_만료_쪽에_맡긴다() {
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(List.of(offer(1, 11, now.minusMinutes(1), 900L)));
        when(mapper.findReservationStatus(900L)).thenReturn("PENDING");

        assertThat(service.expire(WAITLIST, now)).isFalse();
        verify(seatReturn, never()).returnHeldSeats(anyLong(), anyList(), anyLong());
    }

    @Test
    void 구매권_예매가_확정되면_구매_완료로_바꾼다() {
        when(mapper.findOffersByReservation(900L)).thenReturn(List.of(offer(1, 11, now.plusMinutes(5), 900L)));
        when(mapper.countActiveOffers(WAITLIST)).thenReturn(0);

        service.afterReservationConfirmed(900L, EVENT, MEMBER);

        verify(mapper).closeOffers(eq(List.of(1L)), eq("PURCHASED"), any());
        verify(mapper).updateStatus(eq(WAITLIST), eq("OFFERED"), eq("COMPLETED"), any());
        verify(mapper, never()).cancelWaitingOfMember(anyLong(), anyLong(), any());
    }

    @Test
    void 직접_예매가_확정되면_같은_회차_대기를_자동_취소한다() {
        when(mapper.findOffersByReservation(901L)).thenReturn(List.of());

        service.afterReservationConfirmed(901L, EVENT, MEMBER);

        verify(mapper).cancelWaitingOfMember(eq(MEMBER), eq(EVENT), any());
        verify(mapper, never()).closeOffers(anyList(), anyString(), any());
    }
}
