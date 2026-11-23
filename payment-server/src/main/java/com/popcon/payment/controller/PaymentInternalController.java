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
 * [T-07] 메인 앱(Spring A·B·C)만 부르는 내부 API. NGINX에 연결하지 않고 Docker 내부망에서만 열려 있다.
 * TODO(확인 필요): 운영 배포 시 내부 호출 인증(공유 비밀 헤더 또는 mTLS) 추가
 */
@RestController
@Profile("payment")
public class PaymentInternalController {
    private final PaymentService paymentService;

    public PaymentInternalController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    public record PayRequest(long orderId, long memberId) {}

    @PostMapping("/internal/payments")
    public Map<String, Object> pay(@RequestBody PayRequest request) {
        return Map.of("orderId", request.orderId(), "status", paymentService.pay(request.orderId(), request.memberId()));
    }

    @ExceptionHandler(PaymentException.class)
    public ResponseEntity<Map<String, String>> handle(PaymentException e) {
        return ResponseEntity.status(e.getStatus()).body(Map.of("message", e.getMessage()));
    }
}
