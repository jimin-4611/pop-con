package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.GradeRow;
import com.popcon.waitlist.mapper.WaitlistMapper.NewOffer;
import com.popcon.waitlist.mapper.WaitlistMapper.OfferRow;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.mapper.WaitlistMapper.Waiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [W-03] 반환 좌석 대기열 배정 단위 테스트 */
class WaitlistAssignmentListenerTest {
    private static final long EVENT = 7L;
    private static final LocalDateTime FAR = LocalDateTime.now(Policy.ZONE).plusYears(1);

    private WaitlistMapper mapper;
    private TicketingBookingMapper bookingMapper;
    private MemberHoldingCounter holdingCounter;
    private OfferExpirySanction sanction;
    private NotificationService notifications;
    private WaitlistAssignmentListener listener;

    @BeforeEach
    void setUp() {
        mapper = mock(WaitlistMapper.class);
        bookingMapper = mock(TicketingBookingMapper.class);
        holdingCounter = mock(MemberHoldingCounter.class);
        sanction = mock(OfferExpirySanction.class);
        notifications = mock(NotificationService.class);
        listener = new WaitlistAssignmentListener(mapper, bookingMapper, holdingCounter, sanction, notifications);
        when(mapper.findTicketingByEvent(EVENT)).thenReturn(ticketing("APPROVED", FAR));
        when(mapper.updateStatus(anyLong(), eq("WAITING"), eq("OFFERED"), any())).thenReturn(1);
        when(mapper.holdSeatsForOffer(anyList(), anyLong(), any()))
                .thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).size());
    }

    private static SaleTicketing ticketing(String status, LocalDateTime closesAt) {
        return new SaleTicketing(1L, EVENT, 9L, "뮤지컬", status, LocalDateTime.now(Policy.ZONE).minusDays(1), closesAt, 4, 99L,
                FAR, 2);
    }

    private static LockedSeat booked(long seatId, int price) {
        return new LockedSeat(seatId, "BOOKED", null, null, price);
    }

    @Test
    void 신청_순으로_등급과_매수가_맞는_대기자에게_구매권을_준다() {
        List<Long> seats = List.of(11L, 12L);
        when(bookingMapper.lockSeatsByIds(seats)).thenReturn(List.of(booked(11, 30000), booked(12, 30000)));
        // 1번 대기자는 50000원 2매를 원해 건너뛰고, 2번 대기자(모든 등급 1매)가 받는다
        when(mapper.findWaitingQueue(eq(EVENT), anyInt())).thenReturn(List.of(new Waiter(1, 100, 2), new Waiter(2, 200, 1)));
        when(mapper.findGrades(List.of(1L, 2L))).thenReturn(List.of(new GradeRow(1, 50000)));

        List<Long> claimed = listener.beforeSeatsReturned(EVENT, seats);

        assertThat(claimed).containsExactly(11L);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NewOffer>> offers = ArgumentCaptor.forClass(List.class);
        verify(mapper).insertOffers(offers.capture());
        assertThat(offers.getValue()).singleElement().satisfies(offer -> {
            assertThat(offer.memberId()).isEqualTo(200);
            assertThat(offer.seatId()).isEqualTo(11);
            assertThat(offer.expiresAt()).isAfter(LocalDateTime.now(Policy.ZONE).plusMinutes(29));
        });
        verify(mapper).holdSeatsForOffer(eq(List.of(11L)), eq(200L), any());
        verify(mapper, never()).updateStatus(eq(1L), anyString(), anyString(), any());
        verify(notifications).notifyAfterCommit(eq(200L), eq(NotificationType.WAITLIST_OFFER), anyString(),
                startsWith("뮤지컬 2회차 1매."), eq(WaitlistLinks.MY_WAITLIST));
    }

    @Test
    void 판매가_끝났으면_구매권을_주지_않는다() {
        List<Long> seats = List.of(11L);
        when(bookingMapper.lockSeatsByIds(seats)).thenReturn(List.of(booked(11, 30000)));
        when(mapper.findTicketingByEvent(EVENT)).thenReturn(ticketing("APPROVED", LocalDateTime.now(Policy.ZONE).minusMinutes(1)));

        assertThat(listener.beforeSeatsReturned(EVENT, seats)).isEmpty();
        verify(mapper, never()).findWaitingQueue(anyLong(), anyInt());
    }

    @Test
    void 보유_매수가_한도를_넘게_되는_대기자는_건너뛴다() {
        List<Long> seats = List.of(11L);
        when(bookingMapper.lockSeatsByIds(seats)).thenReturn(List.of(booked(11, 30000)));
        when(mapper.findWaitingQueue(eq(EVENT), anyInt())).thenReturn(List.of(new Waiter(1, 100, 1), new Waiter(2, 200, 1)));
        when(holdingCounter.count(EVENT, 100)).thenReturn(4);

        assertThat(listener.beforeSeatsReturned(EVENT, seats)).containsExactly(11L);
        verify(mapper).holdSeatsForOffer(eq(List.of(11L)), eq(200L), any());
    }

    @Test
    void 그_사이_대기를_취소했으면_다음_대기자에게_준다() {
        List<Long> seats = List.of(11L);
        when(bookingMapper.lockSeatsByIds(seats)).thenReturn(List.of(booked(11, 30000)));
        when(mapper.findWaitingQueue(eq(EVENT), anyInt())).thenReturn(List.of(new Waiter(1, 100, 1), new Waiter(2, 200, 1)));
        when(mapper.updateStatus(eq(1L), eq("WAITING"), eq("OFFERED"), any())).thenReturn(0);

        assertThat(listener.beforeSeatsReturned(EVENT, seats)).containsExactly(11L);
        verify(mapper).holdSeatsForOffer(eq(List.of(11L)), eq(200L), any());
    }

    @Test
    void 시간이_남은_구매권_좌석이_돌아오면_같은_대기자에게_다시_잡아_준다() {
        List<Long> seats = List.of(11L);
        LocalDateTime offerExpires = LocalDateTime.now(Policy.ZONE).plusMinutes(10);
        when(bookingMapper.lockSeatsByIds(seats))
                .thenReturn(List.of(new LockedSeat(11, "HOLD", 100L, LocalDateTime.now(Policy.ZONE).plusMinutes(3), 30000)));
        when(mapper.findActiveOffersBySeats(seats)).thenReturn(List.of(
                new OfferRow(5, 1, EVENT, 100, 11, "OFFERED", offerExpires, 14, 77L, LocalDateTime.now(Policy.ZONE))));

        assertThat(listener.beforeSeatsReturned(EVENT, seats)).containsExactly(11L);
        verify(mapper).resetHoldExpiry(List.of(11L), 100L, offerExpires);
        verify(mapper, never()).closeOffers(anyList(), anyString(), any());
        verify(mapper, never()).findWaitingQueue(anyLong(), anyInt());
    }

    @Test
    void 시간이_지난_구매권은_만료_처리하고_다음_대기자에게_넘긴다() {
        List<Long> seats = List.of(11L);
        when(bookingMapper.lockSeatsByIds(seats))
                .thenReturn(List.of(new LockedSeat(11, "HOLD", 100L, LocalDateTime.now(Policy.ZONE).minusMinutes(1), 30000)));
        when(mapper.findActiveOffersBySeats(seats)).thenReturn(List.of(new OfferRow(5, 1, EVENT, 100, 11, "OFFERED",
                LocalDateTime.now(Policy.ZONE).minusMinutes(1), 14, 77L, LocalDateTime.now(Policy.ZONE).minusMinutes(31))));
        when(mapper.countActiveOffers(1L)).thenReturn(0);
        when(mapper.findWaitingQueue(eq(EVENT), anyInt())).thenReturn(List.of(new Waiter(2, 200, 1)));

        assertThat(listener.beforeSeatsReturned(EVENT, seats)).containsExactly(11L);
        verify(mapper).closeOffers(eq(List.of(5L)), eq("EXPIRED"), any());
        verify(mapper).updateStatus(eq(1L), eq("OFFERED"), eq("EXPIRED"), any());
        verify(sanction).afterExpiry(eq(100L), any());
        verify(mapper).holdSeatsForOffer(eq(List.of(11L)), eq(200L), any());
    }

    @Test
    void 대기자가_없으면_아무_좌석도_가져가지_않는다() {
        List<Long> seats = List.of(11L);
        when(bookingMapper.lockSeatsByIds(seats)).thenReturn(List.of(booked(11, 30000)));
        when(mapper.findWaitingQueue(eq(EVENT), anyInt())).thenReturn(List.of());

        assertThat(listener.beforeSeatsReturned(EVENT, seats)).isEmpty();
        verify(mapper, never()).insertOffers(anyList());
    }
}
