package com.popcon.orderpayment.service;

import org.springframework.http.HttpStatus;

/** [F][B-04][P] 결제 요청의 사용자용 오류 (화면에 message를 그대로 보여 준다) */
public class OrderPaymentException extends RuntimeException {
    private final HttpStatus status;

    public OrderPaymentException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
