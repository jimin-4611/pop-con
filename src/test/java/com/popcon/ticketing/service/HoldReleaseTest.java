package com.popcon.ticketing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.notification.service.ActivityNotifier;
import com.popcon.ticketing.dto.BookingDtos.MyHold;
import com.popcon.ticketing.dto.BookingDtos.PayRequest;
import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper;
import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper.RequestState;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.ActiveHold;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;
import com.popcon.ticketing.mapper.TicketingBookingMapper.ReservationView;
import com.popcon.ticketing.repository.BookingGuardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * [T-06] BBC-9·BBF-4: 선점 포기(공통 규칙 2)와 다시 들어왔을 때의 내 선점 조회.
 * [T-07] BBC-10: 토스 결제 키 없는 결제 요청은 큐에 넣기 전에 400.
 */
class HoldReleaseTest {
    private static final long RESERVATION = 101L;
    private static final long MEMBER = 3L;
    private static final long EVENT = 7L;
    private static final long TICKETING = 26L;
    private static final LockedReservation PENDING = new LockedReservation(RESERVATION, MEMBER, EVENT, "PENDING", 30000);

    private TicketingBookingMapper mapper;
    private SeatReturnService seatReturn;
    private ReservationOutcomeListener listener;
    private ReservationStateService stateService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        mapper = mock(TicketingBookingMapper.class);
        seatReturn = mock(SeatReturnService.class);
        listener = mock(ReservationOutcomeListener.class);
        ObjectProvider<ReservationOutcomeListener> listeners = mock(ObjectProvider.class);
        when(listeners.orderedStream()).thenAnswer(invocation -> Stream.of(listener));
        ObjectProvider<TicketingSaleHook> noHooks = mock(ObjectProvider.class);
        when(noHooks.orderedStream()).thenAnswer(invocation -> Stream.empty());
        stateService = new ReservationStateService(mapper, mock(BookingGuardRepository.class), seatReturn,
                mock(TicketIssuer.class), listeners, noHooks, mock(ActivityNotifier.class));
        when(mapper.lockReservation(RESERVATION)).thenReturn(PENDING);
        when(mapper.findItemSeatIds(RESERVATION, "PENDING")).thenReturn(List.of(20L, 21L));
        when(mapper.findReleasablePendingIds(MEMBER, EVENT)).thenReturn(List.of(RESERVATION));
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(status));
    }

    @Test
    void 선점을_포기하면_만료와_같은_반환_경로로_좌석을_돌려준다() {
        stateService.releaseHold(RESERVATION, MEMBER);

        var order = inOrder(mapper, seatReturn, listener);
        order.verify(mapper).lockReservation(RESERVATION);
        order.verify(mapper).lockSeatsByIds(List.of(20L, 21L));
        // SeatReturnService가 대기열 배정(W-03)을 먼저 거친다
        order.verify(seatReturn).returnHeldSeats(EVENT, List.of(20L, 21L), MEMBER);
        order.verify(mapper).updateReservationStatus(RESERVATION, "PENDING", "CANCELLED");
        order.verify(listener).afterReleased(eq(PENDING), eq("CANCELLED"), any());
    }

    @Test
    void 남의_예매나_결제_전이_아닌_예매는_포기할_수_없다() {
        assertStatus(() -> stateService.releaseHold(RESERVATION, 99L), HttpStatus.NOT_FOUND);
        when(mapper.lockReservation(RESERVATION))
                .thenReturn(new LockedReservation(RESERVATION, MEMBER, EVENT, "CONFIRMED", 30000));
        assertStatus(() -> stateService.releaseHold(RESERVATION, MEMBER), HttpStatus.CONFLICT);
        verify(seatReturn, never()).returnHeldSeats(anyLong(), any(), anyLong());
    }

    @Test
    void 결제_중_구매권_그룹_예매_좌석은_여기서_풀지_않는다() {
        when(mapper.isPaymentInProgress(RESERVATION)).thenReturn(true);
        assertStatus(() -> stateService.releaseHold(RESERVATION, MEMBER), HttpStatus.CONFLICT);

        when(mapper.isPaymentInProgress(RESERVATION)).thenReturn(false);
        when(mapper.isOfferReservation(RESERVATION)).thenReturn(true);
        assertStatus(() -> stateService.releaseHold(RESERVATION, MEMBER), HttpStatus.CONFLICT);

        when(mapper.isOfferReservation(RESERVATION)).thenReturn(false);
        when(mapper.findReleasablePendingIds(MEMBER, EVENT)).thenReturn(List.of());
        assertStatus(() -> stateService.releaseHold(RESERVATION, MEMBER), HttpStatus.CONFLICT);

        verify(seatReturn, never()).returnHeldSeats(anyLong(), any(), anyLong());
        verify(mapper, never()).updateReservationStatus(anyLong(), anyString(), anyString());
    }

    // ----- PaymentRequestService: 포기·내 선점 조회·결제 요청 정적 검증 -----

    private final LocalDateTime now = LocalDateTime.now(com.popcon.common.constant.Policy.ZONE);

    private PaymentRequestService payments(ReservationStateService state, PaymentRequestOutboxMapper outbox,
                                           PaymentServerClient server) {
        return new PaymentRequestService(state, mapper, mock(RestClient.class), server, outbox, new ObjectMapper());
    }

    @Test
    void 결제_요청이_큐에_있으면_포기하지_않고_거절된_요청만_남았으면_포기한다() {
        ReservationStateService state = mock(ReservationStateService.class);
        PaymentRequestOutboxMapper outbox = mock(PaymentRequestOutboxMapper.class);
        PaymentRequestService service = payments(state, outbox, mock(PaymentServerClient.class));
        when(mapper.findReservationView(RESERVATION, MEMBER))
                .thenReturn(new ReservationView(RESERVATION, "PENDING", null, 30000, now.plusMinutes(3)));

        when(outbox.findRequest(RESERVATION)).thenReturn(new RequestState("PENDING", null));
        assertStatus(() -> service.releaseHold(RESERVATION, MEMBER), HttpStatus.CONFLICT);
        verify(state, never()).releaseHold(anyLong(), anyLong());

        when(outbox.findRequest(RESERVATION)).thenReturn(new RequestState("PUBLISHED", "결제 정보가 주문과 맞지 않아요."));
        service.releaseHold(RESERVATION, MEMBER);
        verify(state).releaseHold(RESERVATION, MEMBER);
    }

    @Test
    void 남의_예매는_포기_요청도_404() {
        PaymentRequestService service = payments(mock(ReservationStateService.class),
                mock(PaymentRequestOutboxMapper.class), mock(PaymentServerClient.class));

        assertStatus(() -> service.releaseHold(RESERVATION, 99L), HttpStatus.NOT_FOUND);
    }

    private PaymentRequestService withTicketing() {
        when(mapper.findBookingTicketing(TICKETING)).thenReturn(new BookingTicketing(TICKETING, EVENT, 9L,
                now.minusHours(1), now.plusHours(1), 4, null, now.plusDays(3)));
        return payments(mock(ReservationStateService.class), mock(PaymentRequestOutboxMapper.class),
                mock(PaymentServerClient.class));
    }

    @Test
    void 다시_들어오면_살아_있는_내_선점을_좌석과_함께_돌려준다() {
        PaymentRequestService service = withTicketing();
        when(mapper.findMyActiveHold(MEMBER, EVENT)).thenReturn(new ActiveHold(RESERVATION, 20000, now.plusMinutes(3), false));
        when(mapper.findReservationView(RESERVATION, MEMBER))
                .thenReturn(new ReservationView(RESERVATION, "PENDING", null, 20000, now.plusMinutes(3)));

        MyHold hold = service.myHold(TICKETING, MEMBER);

        assertThat(hold).isNotNull();
        assertThat(hold.reservationId()).isEqualTo(RESERVATION);
        assertThat(hold.seatIds()).containsExactly(20L, 21L);
        assertThat(hold.displayStatus()).isEqualTo("HOLDING");
    }

    @Test
    void 만료된_선점이나_선점이_없으면_null이고_결제_중이면_확정_대기로_돌려준다() {
        PaymentRequestService service = withTicketing();
        assertThat(service.myHold(TICKETING, MEMBER)).isNull();

        when(mapper.findMyActiveHold(MEMBER, EVENT)).thenReturn(new ActiveHold(RESERVATION, 20000, now.minusSeconds(1), false));
        when(mapper.findReservationView(RESERVATION, MEMBER))
                .thenReturn(new ReservationView(RESERVATION, "PENDING", null, 20000, now.minusSeconds(1)));
        assertThat(service.myHold(TICKETING, MEMBER)).isNull();

        when(mapper.findReservationView(RESERVATION, MEMBER))
                .thenReturn(new ReservationView(RESERVATION, "PENDING", "REQUESTED", 20000, now.minusSeconds(1)));
        assertThat(service.myHold(TICKETING, MEMBER).displayStatus()).isEqualTo("CONFIRMING");
    }

    @Test
    void 없거나_공개되지_않은_회차의_내_선점_조회는_404() {
        PaymentRequestService service = payments(mock(ReservationStateService.class),
                mock(PaymentRequestOutboxMapper.class), mock(PaymentServerClient.class));

        assertStatus(() -> service.myHold(TICKETING, MEMBER), HttpStatus.NOT_FOUND);
    }

    @Test
    void 토스인데_결제창_인증_결과가_없으면_큐에_넣지_않고_400() {
        PaymentRequestOutboxMapper outbox = mock(PaymentRequestOutboxMapper.class);
        PaymentServerClient server = mock(PaymentServerClient.class);
        when(server.requiresPaymentKey()).thenReturn(true);
        PaymentRequestService service = payments(mock(ReservationStateService.class), outbox, server);

        assertStatus(() -> service.requestPayment(RESERVATION, MEMBER, new PayRequest(false, null, null, null)),
                HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.requestPayment(RESERVATION, MEMBER, new PayRequest(false, "pk", " ", 30000)),
                HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.requestPayment(RESERVATION, MEMBER,
                new PayRequest(false, "k".repeat(65), "popcon-R101", 30000)), HttpStatus.BAD_REQUEST);
        verify(outbox, never()).insertRequest(anyLong(), anyString());
    }

    @Test
    void 모의_PG는_결제_키_없이_큐에_넣는다() {
        PaymentRequestOutboxMapper outbox = mock(PaymentRequestOutboxMapper.class);
        ReservationStateService state = mock(ReservationStateService.class);
        when(state.preparePayment(eq(RESERVATION), eq(MEMBER), anyBoolean(), any())).thenReturn(null);
        when(mapper.findReservationView(RESERVATION, MEMBER))
                .thenReturn(new ReservationView(RESERVATION, "PENDING", null, 30000, now.plusMinutes(3)));
        PaymentRequestService service = payments(state, outbox, mock(PaymentServerClient.class));

        service.requestPayment(RESERVATION, MEMBER, new PayRequest(false, null, null, null));

        verify(outbox).insertRequest(eq(RESERVATION), anyString());
    }
}
