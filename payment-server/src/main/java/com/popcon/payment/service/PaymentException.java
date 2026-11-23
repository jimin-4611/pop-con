package com.popcon.payment.service;

import org.springframework.http.HttpStatus;

/** [T-07] 메인 앱에 그대로 전달할 결제 시작 오류 */
public class PaymentException extends RuntimeException {
    private final HttpStatus status;

    public PaymentException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
