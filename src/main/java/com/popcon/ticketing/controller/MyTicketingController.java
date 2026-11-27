package com.popcon.ticketing.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.dto.AfterSaleDtos.CancelRequest;
import com.popcon.ticketing.dto.AfterSaleDtos.CancelResult;
import com.popcon.ticketing.dto.AfterSaleDtos.ReservationSummary;
import com.popcon.ticketing.dto.AfterSaleDtos.TicketQr;
import com.popcon.ticketing.dto.AfterSaleDtos.TransferRequest;
import com.popcon.ticketing.dto.BookingDtos.PayRequest;
import com.popcon.ticketing.dto.BookingDtos.PaymentCheckout;
import com.popcon.ticketing.mapper.TicketTransferMapper.TransferView;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.MyReservationService;
import com.popcon.ticketing.service.TicketCheckService;
import com.popcon.ticketing.service.TicketTransferService;
import com.popcon.ticketing.service.TransferPaymentService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * [T-09] 예매 내역, [T-10] 취소, [T-16] 모바일 티켓 QR, [T-21] 양도.
 * 정지 계정은 이미 한 예매의 조회·티켓 표시·취소만 된다 (설계서 M-02). 양도 등록·수락은 막는다.
 */
@RestController
@Profile("cluster")
public class MyTicketingController {
    private final MyReservationService reservationService;
    private final TicketCheckService ticketCheckService;
    private final TicketTransferService transferService;
    private final TransferPaymentService transferPaymentService;

    public MyTicketingController(MyReservationService reservationService, TicketCheckService ticketCheckService,
                                 TicketTransferService transferService, TransferPaymentService transferPaymentService) {
        this.reservationService = reservationService;
        this.ticketCheckService = ticketCheckService;
        this.transferService = transferService;
        this.transferPaymentService = transferPaymentService;
    }

    @GetMapping("/api/my/reservations")
    public ResponseEntity<PageResponse<ReservationSummary>> reservations(@ModelAttribute PageRequest page,
                                                                         @AuthenticationPrincipal LoginMember member) {
        return noStore(reservationService.list(memberId(member), page));
    }

    @PostMapping("/api/my/reservations/{reservationId}/cancel")
    public ResponseEntity<CancelResult> cancel(@PathVariable("reservationId") long reservationId,
                                               @RequestBody(required = false) CancelRequest request,
                                               @AuthenticationPrincipal LoginMember member) {
        return noStore(reservationService.cancel(memberId(member), reservationId,
                request == null ? null : request.reservationItemIds()));
    }

    @GetMapping("/api/my/tickets/{ticketId}/qr")
    public ResponseEntity<TicketQr> qr(@PathVariable("ticketId") long ticketId,
                                       @AuthenticationPrincipal LoginMember member) {
        return noStore(ticketCheckService.qr(ticketId, memberId(member)));
    }

    @PostMapping("/api/my/tickets/{ticketId}/transfers")
    public ResponseEntity<TransferView> transfer(@PathVariable("ticketId") long ticketId,
                                                 @RequestBody TransferRequest request,
                                                 @AuthenticationPrincipal LoginMember member) {
        return noStore(transferService.create(activeMemberId(member), ticketId, request.recipientLoginId()));
    }

    @GetMapping("/api/my/transfers/incoming")
    public ResponseEntity<List<TransferView>> incoming(@AuthenticationPrincipal LoginMember member) {
        return noStore(transferService.incoming(memberId(member)));
    }

    @GetMapping("/api/my/transfers/{transferId}")
    public ResponseEntity<TransferView> transferStatus(@PathVariable("transferId") long transferId,
                                                       @AuthenticationPrincipal LoginMember member) {
        return noStore(transferService.view(memberId(member), transferId));
    }

    @PostMapping("/api/my/transfers/{transferId}/cancel")
    public ResponseEntity<TransferView> cancelTransfer(@PathVariable("transferId") long transferId,
                                                       @AuthenticationPrincipal LoginMember member) {
        return noStore(transferService.cancel(memberId(member), transferId));
    }

    @PostMapping("/api/my/transfers/{transferId}/decline")
    public ResponseEntity<TransferView> decline(@PathVariable("transferId") long transferId,
                                                @AuthenticationPrincipal LoginMember member) {
        return noStore(transferService.decline(memberId(member), transferId));
    }

    /** [T-21] 양도 결제 준비. 수락(PAYING)으로 바꾸고 결제창에 넘길 주문 키·금액을 받는다 */
    @PostMapping("/api/my/transfers/{transferId}/checkout")
    public ResponseEntity<PaymentCheckout> checkout(@PathVariable("transferId") long transferId,
                                                    @AuthenticationPrincipal LoginMember member) {
        return noStore(transferPaymentService.checkout(activeMemberId(member), transferId));
    }

    @PostMapping("/api/my/transfers/{transferId}/accept")
    public ResponseEntity<TransferView> accept(@PathVariable("transferId") long transferId,
                                               @RequestBody(required = false) PayRequest request,
                                               @AuthenticationPrincipal LoginMember member) {
        return noStore(transferPaymentService.accept(activeMemberId(member), transferId,
                request == null ? new PayRequest(false, null, null, null) : request));
    }

    private static long memberId(LoginMember member) {
        if (member == null) throw new BookingException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }

    /** 새로 거래를 만드는 요청(양도 등록·수락)은 정지 계정을 막는다 */
    private static long activeMemberId(LoginMember member) {
        long id = memberId(member);
        if (member.isSuspended()) throw new BookingException(HttpStatus.FORBIDDEN, "이용이 제한된 계정이에요.");
        return id;
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
