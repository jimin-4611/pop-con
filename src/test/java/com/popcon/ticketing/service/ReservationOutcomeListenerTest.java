package com.popcon.ticketing.service;

import com.popcon.ticketing.dto.BookingDtos.PaymentResultMessage;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;
import com.popcon.ticketing.repository.BookingGuardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-08][T-20] 예매 확정·반환 뒤 리스너(그룹 예매)를 같은 트랜잭션에서 부르는지 */
class ReservationOutcomeListenerTest {
    private static final LockedReservation PENDING = new LockedReservation(101L, 3L, 7L, "PENDING", 30000);

    private TicketingBookingMapper mapper;
    private SeatReturnService seatReturn;
    private TicketIssuer issuer;
    private ReservationOutcomeListener listener;
    private ReservationStateService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        mapper = mock(TicketingBookingMapper.class);
        seatReturn = mock(SeatReturnService.class);
        issuer = mock(TicketIssuer.class);
        listener = mock(ReservationOutcomeListener.class);
        ObjectProvider<ReservationOutcomeListener> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(invocation -> Stream.of(listener));
        ObjectProvider<TicketingSaleHook> noHooks = mock(ObjectProvider.class);
        when(noHooks.orderedStream()).thenAnswer(invocation -> Stream.empty());
        service = new ReservationStateService(mapper, mock(BookingGuardRepository.class), seatReturn, issuer, provider, noHooks,
                mock(com.popcon.notification.service.ActivityNotifier.class));
        when(mapper.lockReservation(101L)).thenReturn(PENDING);
        when(mapper.findItemSeatIds(101L, "PENDING")).thenReturn(List.of(20L));
    }

    private static PaymentResultMessage message(String result) {
        return new PaymentResultMessage("RESERVATION", 101L, 3L, result, 30000, "tid");
    }

    @Test
    void 확정한_뒤에_리스너를_부른다() {
        when(mapper.bookSeats(List.of(20L), 3L)).thenReturn(1);

        service.applyPaymentResult(message("APPROVED"));

        var order = inOrder(mapper, issuer, listener);
        order.verify(mapper).updateReservationStatus(101L, "PENDING", "CONFIRMED");
        order.verify(issuer).issueForReservation(101L);
        order.verify(listener).afterConfirmed(eq(PENDING), any());
        verify(listener, never()).afterReleased(any(), anyString(), any());
    }

    @Test
    void 결제가_실패해_좌석을_반환한_뒤에_리스너를_부른다() {
        service.applyPaymentResult(message("FAILED"));

        var order = inOrder(seatReturn, mapper, listener);
        order.verify(seatReturn).returnHeldSeats(7L, List.of(20L), 3L);
        order.verify(mapper).updateReservationStatus(101L, "PENDING", "CANCELLED");
        order.verify(listener).afterReleased(eq(PENDING), eq("CANCELLED"), any());
    }

    @Test
    void 확정할_좌석이_맞지_않으면_리스너를_부르지_않는다() {
        when(mapper.bookSeats(List.of(20L), 3L)).thenReturn(0);
        assertThatThrownBy(() -> service.applyPaymentResult(message("APPROVED"))).isInstanceOf(IllegalStateException.class);
        verify(listener, never()).afterConfirmed(any(), any());
    }
}
