package com.popcon.payment.controller;

import com.popcon.payment.service.PaymentException;
import com.popcon.payment.service.PaymentService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * [T-07][T-21] 메인 앱(Spring A·B·C)만 부르는 내부 API. NGINX에 연결하지 않고 Docker 내부망에서만 열려 있고,
 * 공유 비밀 헤더(InternalTokenFilter)가 맞아야 한다.
 */
@RestController
@Profile("payment")
public class PaymentInternalController {
    private final PaymentService paymentService;

    public PaymentInternalController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    public record PayRequest(long orderId, long memberId) {}

    public record TransferPayRequest(long transferId, long memberId) {}

    @PostMapping("/internal/payments")
    public Map<String, Object> pay(@RequestBody PayRequest request) {
        return Map.of("orderId", request.orderId(),
                "status", paymentService.payReservation(request.orderId(), request.memberId()));
    }

    @PostMapping("/internal/payments/transfer")
    public Map<String, Object> payTransfer(@RequestBody TransferPayRequest request) {
        return Map.of("transferId", request.transferId(),
                "status", paymentService.payTransfer(request.transferId(), request.memberId()));
    }

    @ExceptionHandler(PaymentException.class)
    public ResponseEntity<Map<String, String>> handle(PaymentException e) {
        return ResponseEntity.status(e.getStatus()).body(Map.of("message", e.getMessage()));
    }
}
