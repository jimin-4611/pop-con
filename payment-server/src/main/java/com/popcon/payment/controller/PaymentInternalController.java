package com.popcon.payment.controller;

import com.popcon.payment.service.OrderType;
import com.popcon.payment.service.PaymentException;
import com.popcon.payment.service.PaymentService;
import com.popcon.payment.service.PaymentService.Checkout;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * [T-07][T-21][F][B-04][P] 메인 앱(Spring A·B·C)만 부르는 내부 API. NGINX에 연결하지 않고 Docker 내부망에서만 열려 있고,
 * 공유 비밀 헤더(InternalTokenFilter)가 맞아야 한다.
 * paymentKey·orderKey·amount는 결제창(토스) 인증 결과. 모의 PG는 비워서 보낸다.
 * orderType: RESERVATION(비우면 이 값) / FUNDING / STAY / ENTRY. 양도(TRANSFER)는 /internal/payments/transfer로만 받는다.
 */
@RestController
@Profile("payment")
public class PaymentInternalController {
    private final PaymentService paymentService;

    public PaymentInternalController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    public record CheckoutRequest(String orderType, long orderId, long memberId) {}

    public record PayRequest(String orderType, long orderId, long memberId, String paymentKey, String orderKey,
                             Integer amount) {}

    public record TransferPayRequest(long transferId, long memberId, String paymentKey, String orderKey, Integer amount) {}

    @PostMapping("/internal/payments/checkout")
    public Checkout checkout(@RequestBody CheckoutRequest request) {
        if (request.orderType() == null) throw new PaymentException(HttpStatus.BAD_REQUEST, "주문 종류가 올바르지 않아요.");
        return paymentService.checkout(OrderType.parse(request.orderType()), request.orderId(), request.memberId());
    }

    @PostMapping("/internal/payments")
    public Map<String, Object> pay(@RequestBody PayRequest request) {
        return Map.of("orderId", request.orderId(), "status", paymentService.pay(orderType(request),
                request.orderId(), request.memberId(), request.paymentKey(), request.orderKey(), request.amount()));
    }

    /** [T-07] 테스트 환경 전용 결제 건너뛰기 (popcon.payment.allow-skip=true일 때만) */
    @PostMapping("/internal/payments/skip")
    public Map<String, Object> skip(@RequestBody PayRequest request) {
        return Map.of("orderId", request.orderId(), "status", paymentService.skip(orderType(request),
                request.orderId(), request.memberId()));
    }

    @PostMapping("/internal/payments/transfer")
    public Map<String, Object> payTransfer(@RequestBody TransferPayRequest request) {
        return Map.of("transferId", request.transferId(), "status", paymentService.pay(OrderType.TRANSFER,
                request.transferId(), request.memberId(), request.paymentKey(), request.orderKey(), request.amount()));
    }

    private static OrderType orderType(PayRequest request) {
        OrderType type = OrderType.parse(request.orderType());
        if (type == OrderType.TRANSFER) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "양도 결제는 양도 결제 주소로 요청해 주세요.");
        }
        return type;
    }

    @ExceptionHandler(PaymentException.class)
    public ResponseEntity<Map<String, String>> handle(PaymentException e) {
        return ResponseEntity.status(e.getStatus()).body(Map.of("message", e.getMessage()));
    }
}
