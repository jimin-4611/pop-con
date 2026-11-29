package com.popcon.stay.service;

import org.springframework.http.HttpStatus;

/** [B] 화면에 그대로 보여 줄 메시지가 있는 숙소 오류 */
public class StayException extends RuntimeException {
    private final HttpStatus status;

    public StayException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
