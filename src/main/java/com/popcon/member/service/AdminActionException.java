package com.popcon.member.service;

import org.springframework.http.HttpStatus;

/** 관리자 조치를 할 수 없을 때. 화면에 그대로 보여 줄 메시지와 HTTP 상태를 담는다 */
public class AdminActionException extends RuntimeException {

    private final HttpStatus status;

    public AdminActionException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
