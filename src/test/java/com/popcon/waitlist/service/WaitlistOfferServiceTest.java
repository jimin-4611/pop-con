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
import org.springframework.dao.CannotAcquireLockException;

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
    void 구매는_구매권에_붙은_예매를_좌석보다_먼저_잠근다() {
        // 결제 준비·선점 만료(예매 → 좌석)와 같은 순서라야 같은 예매에 동시에 들어와도 교착하지 않는다 (WL-2)
        List<OfferRow> offers = List.of(offer(1, 11, now.plusMinutes(20), 900L));
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(offers);
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(offers);
        when(mapper.findReservationStatus(900L)).thenReturn("PENDING");

        service.purchase(MEMBER, WAITLIST);

        InOrder order = inOrder(bookingMapper, mapper);
        order.verify(mapper).findReservationStatus(900L);
        order.verify(bookingMapper).lockSeatsByIds(List.of(11L));
        order.verify(mapper).lockActiveOffers(WAITLIST);
        verify(mapper, never()).lockReservationStatusNowait(anyLong());
        verify(writer).response(eq(900L), any(), any(), any());
    }

    @Test
    void 구매가_미리_본_뒤_동시_구매가_만든_예매는_기다리지_않고_잠가_그_예매를_돌려준다() {
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(List.of(offer(1, 11, now.plusMinutes(20), null)));
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(List.of(offer(1, 11, now.plusMinutes(20), 900L)));
        when(mapper.lockReservationStatusNowait(900L)).thenReturn("PENDING");

        service.purchase(MEMBER, WAITLIST);

        verify(writer, never()).create(anyLong(), any(), anyList(), any());
        verify(writer).response(eq(900L), any(), any(), any());
        // 좌석을 쥔 채 기다리는 잠금(FOR UPDATE)은 쓰지 않는다
        verify(mapper, never()).findReservationStatus(900L);
    }

    @Test
    void 구매가_미리_본_뒤_생긴_예매를_다른_트랜잭션이_잡고_있으면_상태가_바뀐_것으로_거절한다() {
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(List.of(offer(1, 11, now.plusMinutes(20), null)));
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(List.of(offer(1, 11, now.plusMinutes(20), 900L)));
        when(mapper.lockReservationStatusNowait(900L)).thenThrow(new CannotAcquireLockException("NOWAIT"));

        assertThatThrownBy(() -> service.purchase(MEMBER, WAITLIST)).isInstanceOf(BookingException.class)
                .hasMessageContaining("상태가 바뀌었어요");
        verify(writer, never()).create(anyLong(), any(), anyList(), any());
        verify(mapper, never()).setOfferReservation(anyList(), anyLong());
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
    void 만료가_미리_본_뒤_구매가_커밋돼_예매가_붙었으면_끝내지_않는다() {
        // peek(잠금 없는 조회)에는 예매가 없고, 좌석·구매권을 잠근 뒤에는 방금 만든 결제 전 예매가 보인다
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(List.of(offer(1, 11, now.minusMinutes(1), null)));
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(List.of(offer(1, 11, now.minusMinutes(1), 900L)));
        when(mapper.findReservationStatus(900L)).thenReturn("PENDING");

        assertThat(service.expire(WAITLIST, now)).isFalse();

        verify(mapper, never()).closeOffers(anyList(), anyString(), any());
        verify(mapper, never()).updateStatus(anyLong(), anyString(), anyString(), any());
        verify(seatReturn, never()).returnHeldSeats(anyLong(), anyList(), anyLong());
        verify(sanction, never()).afterExpiry(anyLong(), any());
        // 좌석을 쥔 채 예매를 잠그지 않는다 (잠금 순서: 예매 → 좌석)
        verify(mapper, never()).findReservationStatus(900L);
        verify(bookingMapper, never()).lockReservation(anyLong());
    }

    @Test
    void 포기가_미리_본_뒤_구매가_커밋돼_예매가_붙었으면_상태가_바뀐_것으로_거절한다() {
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(List.of(offer(1, 11, now.plusMinutes(20), null)));
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(List.of(offer(1, 11, now.plusMinutes(20), 900L)));
        when(mapper.findReservationStatus(900L)).thenReturn("PENDING");
        when(bookingMapper.isPaymentInProgress(900L)).thenReturn(true);

        assertThatThrownBy(() -> service.decline(MEMBER, WAITLIST)).isInstanceOf(BookingException.class)
                .hasMessageContaining("상태가 바뀌었어요");

        verify(mapper, never()).closeOffers(anyList(), anyString(), any());
        verify(seatReturn, never()).returnHeldSeats(anyLong(), anyList(), anyLong());
        verify(bookingMapper, never()).updateReservationStatus(anyLong(), anyString(), anyString());
    }

    @Test
    void 결제가_시작되지_않은_예매가_있으면_포기할_때_예매를_먼저_잠그고_끝낸_뒤_취소한다() {
        List<OfferRow> offers = List.of(offer(1, 11, now.plusMinutes(20), 900L));
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(offers);
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(offers);
        when(mapper.findReservationStatus(900L)).thenReturn("PENDING");

        service.decline(MEMBER, WAITLIST);

        InOrder order = inOrder(bookingMapper, mapper, seatReturn);
        order.verify(bookingMapper).lockReservation(900L);
        order.verify(bookingMapper).lockSeatsByIds(List.of(11L));
        order.verify(mapper).lockActiveOffers(WAITLIST);
        order.verify(mapper).closeOffers(eq(List.of(1L)), eq("DECLINED"), any());
        order.verify(seatReturn).returnHeldSeats(EVENT, List.of(11L), MEMBER);
        order.verify(bookingMapper).updateReservationStatus(900L, "PENDING", "CANCELLED");
    }

    @Test
    void 끝난_예매가_남은_구매권은_만료하면_좌석을_반환한다() {
        List<OfferRow> offers = List.of(offer(1, 11, now.minusMinutes(1), 900L));
        when(mapper.findOffersByWaitlist(WAITLIST)).thenReturn(offers);
        when(mapper.lockActiveOffers(WAITLIST)).thenReturn(offers);
        when(mapper.findReservationStatus(900L)).thenReturn("CANCELLED");

        assertThat(service.expire(WAITLIST, now)).isTrue();
        verify(mapper).closeOffers(eq(List.of(1L)), eq("EXPIRED"), any());
        verify(mapper).updateStatus(eq(WAITLIST), eq("OFFERED"), eq("EXPIRED"), any());
        verify(seatReturn).returnHeldSeats(EVENT, List.of(11L), MEMBER);
        verify(sanction).afterExpiry(MEMBER, now);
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
