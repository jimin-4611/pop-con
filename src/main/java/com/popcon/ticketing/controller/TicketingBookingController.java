package com.popcon.ticketing.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.dto.BookingDtos.HoldRequest;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.dto.BookingDtos.MyHold;
import com.popcon.ticketing.dto.BookingDtos.PayRequest;
import com.popcon.ticketing.dto.BookingDtos.PaymentCheckout;
import com.popcon.ticketing.dto.BookingDtos.ReservationStatus;
import com.popcon.ticketing.dto.BookingDtos.SeatStatus;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.PaymentRequestService;
import com.popcon.ticketing.service.SeatHoldService;
import com.popcon.ticketing.service.SeatTakenException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** [T-06][T-07][T-08] 좌석 상태 조회, 좌석 선점, 결제 준비·요청, 예매 상태 조회 */
@RestController
@Profile("cluster")
public class TicketingBookingController {
    private final SeatHoldService seatHoldService;
    private final PaymentRequestService paymentRequestService;

    public TicketingBookingController(SeatHoldService seatHoldService, PaymentRequestService paymentRequestService) {
        this.seatHoldService = seatHoldService;
        this.paymentRequestService = paymentRequestService;
    }

    @GetMapping("/api/ticketing/{ticketingId}/seats")
    public ResponseEntity<List<SeatStatus>> seats(@PathVariable("ticketingId") long ticketingId,
                                                  @AuthenticationPrincipal LoginMember member) {
        return noStore(seatHoldService.seatStatuses(ticketingId, memberId(member)));
    }

    @PostMapping("/api/ticketing/{ticketingId}/holds")
    public ResponseEntity<HoldResponse> hold(@PathVariable("ticketingId") long ticketingId,
                                             @RequestBody HoldRequest request,
                                             @AuthenticationPrincipal LoginMember member) {
        return noStore(seatHoldService.hold(ticketingId, memberId(member), request.seatIds()));
    }

    /** [T-06][T-07] 이 회차의 내 선점(결제 전·결제 중). 없으면 204. 예매 화면이 "이어서 결제 / 선점 포기"를 보여 준다 */
    @GetMapping("/api/ticketing/{ticketingId}/holds/mine")
    public ResponseEntity<MyHold> myHold(@PathVariable("ticketingId") long ticketingId,
                                         @AuthenticationPrincipal LoginMember member) {
        MyHold hold = paymentRequestService.myHold(ticketingId, loggedInMemberId(member));
        return hold == null ? ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build() : noStore(hold);
    }

    /** [T-06] 선점 포기 (공통 규칙 2). 좌석은 대기열 배정을 먼저 거쳐 반환된다. 정지 계정도 자기 선점은 풀 수 있다 */
    @PostMapping("/api/ticketing/reservations/{reservationId}/release")
    public ResponseEntity<ReservationStatus> releaseHold(@PathVariable("reservationId") long reservationId,
                                                         @AuthenticationPrincipal LoginMember member) {
        return noStore(paymentRequestService.releaseHold(reservationId, loggedInMemberId(member)));
    }

    @PostMapping("/api/ticketing/reservations/{reservationId}/payment/checkout")
    public ResponseEntity<PaymentCheckout> checkout(@PathVariable("reservationId") long reservationId,
                                                    @RequestBody(required = false) PayRequest request,
                                                    @AuthenticationPrincipal LoginMember member) {
        return noStore(paymentRequestService.checkout(reservationId, memberId(member),
                request != null && request.agreeNoCancel()));
    }

    @PostMapping("/api/ticketing/reservations/{reservationId}/payment")
    public ResponseEntity<ReservationStatus> pay(@PathVariable("reservationId") long reservationId,
                                                 @RequestBody(required = false) PayRequest request,
                                                 @AuthenticationPrincipal LoginMember member) {
        return noStore(paymentRequestService.requestPayment(reservationId, memberId(member),
                request == null ? new PayRequest(false, null, null, null) : request));
    }

    /** [T-07] 테스트 환경 전용: 결제창 없이 예매 확정 (popcon.payment.allow-skip=true일 때만) */
    @PostMapping("/api/ticketing/reservations/{reservationId}/payment/skip")
    public ResponseEntity<ReservationStatus> skipPayment(@PathVariable("reservationId") long reservationId,
                                                         @RequestBody(required = false) PayRequest request,
                                                         @AuthenticationPrincipal LoginMember member) {
        return noStore(paymentRequestService.skipPayment(reservationId, memberId(member),
                request != null && request.agreeNoCancel()));
    }

    @GetMapping("/api/ticketing/reservations/{reservationId}")
    public ResponseEntity<ReservationStatus> status(@PathVariable("reservationId") long reservationId,
                                                    @AuthenticationPrincipal LoginMember member) {
        // 정지 계정도 기존 예매 조회는 할 수 있다 (AGENTS.md 7장). 본인 예매인지는 서비스가 본다
        return noStore(paymentRequestService.status(reservationId, loggedInMemberId(member)));
    }

    @ExceptionHandler(BookingException.class)
    public ResponseEntity<Map<String, Object>> handle(BookingException e) {
        Map<String, Object> body = e instanceof SeatTakenException taken
                // [T-06] 잡힌 좌석과 대체 좌석. 화면은 전체 좌석을 다시 받지 않고 이 값으로 고친다
                ? Map.of("message", e.getMessage(), "takenSeatIds", taken.takenSeatIds(),
                        "suggestedSeatIds", taken.suggestedSeatIds())
                : Map.of("message", e.getMessage());
        return ResponseEntity.status(e.getStatus()).cacheControl(CacheControl.noStore()).body(body);
    }

    private static long memberId(LoginMember member) {
        long memberId = loggedInMemberId(member);
        // 정지 계정은 기존 예매 조회·취소만 가능 (AGENTS.md 7장)
        if (member.isSuspended()) throw new BookingException(HttpStatus.FORBIDDEN, "이용이 제한된 계정이에요.");
        return memberId;
    }

    private static long loggedInMemberId(LoginMember member) {
        if (member == null) throw new BookingException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
