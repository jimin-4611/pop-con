package com.popcon.orderpayment.controller;

import com.popcon.entry.service.EntryException;
import com.popcon.funding.service.FundingException;
import com.popcon.member.security.LoginMember;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderPaymentStatus;
import com.popcon.orderpayment.dto.OrderPaymentDtos.PayRequest;
import com.popcon.orderpayment.dto.OrderPaymentDtos.PaymentMode;
import com.popcon.orderpayment.service.OrderPaymentException;
import com.popcon.orderpayment.service.OrderPaymentService;
import com.popcon.stay.service.StayException;
import com.popcon.ticketing.dto.BookingDtos.PaymentCheckout;
import com.popcon.ticketing.service.BookingException;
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

import java.util.Map;

/**
 * [F][B-04][P] 펀딩 후원·숙소 예약·입장권 결제 API (/api/my/** 는 로그인 필요, 정지 계정의 POST는 SuspendedMemberInterceptor가 막는다).
 * {type}: funding / stay / entry, {orderId}: 후원 ID / 숙소 예약 ID / 입장권 구매(선점) ID.
 */
@RestController
public class OrderPaymentController {
    private final OrderPaymentService service;

    public OrderPaymentController(OrderPaymentService service) {
        this.service = service;
    }

    /** 화면이 결제 버튼과 결제 건너뛰기(테스트) 버튼을 보여 줄지 */
    @GetMapping("/api/my/order-payments/mode")
    public PaymentMode mode() {
        return service.mode();
    }

    @GetMapping("/api/my/order-payments/{type}/{orderId}")
    public ResponseEntity<OrderPaymentStatus> status(@PathVariable("type") String type,
                                                     @PathVariable("orderId") long orderId,
                                                     @AuthenticationPrincipal LoginMember member) {
        return noStore(service.status(type(type), orderId, memberId(member)));
    }

    @PostMapping("/api/my/order-payments/{type}/{orderId}/checkout")
    public ResponseEntity<PaymentCheckout> checkout(@PathVariable("type") String type,
                                                    @PathVariable("orderId") long orderId,
                                                    @AuthenticationPrincipal LoginMember member) {
        return noStore(service.checkout(type(type), orderId, memberId(member)));
    }

    @PostMapping("/api/my/order-payments/{type}/{orderId}/pay")
    public ResponseEntity<OrderPaymentStatus> pay(@PathVariable("type") String type,
                                                  @PathVariable("orderId") long orderId,
                                                  @RequestBody(required = false) PayRequest request,
                                                  @AuthenticationPrincipal LoginMember member) {
        PayRequest body = request == null ? new PayRequest(null, null, null) : request;
        return noStore(service.pay(type(type), orderId, memberId(member), body));
    }

    /** 테스트 환경 전용 결제 건너뛰기 (popcon.payment.allow-skip=true일 때만) */
    @PostMapping("/api/my/order-payments/{type}/{orderId}/skip")
    public ResponseEntity<OrderPaymentStatus> skip(@PathVariable("type") String type,
                                                   @PathVariable("orderId") long orderId,
                                                   @AuthenticationPrincipal LoginMember member) {
        return noStore(service.skip(type(type), orderId, memberId(member)));
    }

    @ExceptionHandler(OrderPaymentException.class)
    public ResponseEntity<Map<String, String>> handle(OrderPaymentException e) {
        return error(e.getStatus(), e.getMessage());
    }

    /** 결제 서버 준비 호출(PaymentServerClient)의 오류 */
    @ExceptionHandler(BookingException.class)
    public ResponseEntity<Map<String, String>> handle(BookingException e) {
        return error(e.getStatus(), e.getMessage());
    }

    /** 결제 서버가 없는 환경의 결제 건너뛰기에서 도메인 서비스가 던진 오류 */
    @ExceptionHandler(FundingException.class)
    public ResponseEntity<Map<String, String>> handle(FundingException e) {
        return error(e.getStatus(), e.getMessage());
    }

    @ExceptionHandler(StayException.class)
    public ResponseEntity<Map<String, String>> handle(StayException e) {
        return error(e.getStatus(), e.getMessage());
    }

    @ExceptionHandler(EntryException.class)
    public ResponseEntity<Map<String, String>> handle(EntryException e) {
        return error(e.getStatus(), e.getMessage());
    }

    private static OrderPaymentType type(String slug) {
        return OrderPaymentType.fromSlug(slug)
                .orElseThrow(() -> new OrderPaymentException(HttpStatus.NOT_FOUND, "주문을 찾을 수 없어요."));
    }

    private static long memberId(LoginMember member) {
        if (member == null) throw new OrderPaymentException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("message", message));
    }
}
