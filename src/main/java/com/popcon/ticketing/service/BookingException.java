package com.popcon.ticketing.service;

import org.springframework.http.HttpStatus;

/** [T-06][T-07] 사용자에게 그대로 보여줄 메시지가 있는 예매 오류 */
public class BookingException extends RuntimeException {
    private final HttpStatus status;

    public BookingException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
