package com.popcon.entry.service;

import org.springframework.http.HttpStatus;

/** [P] 일반예매 등록·입장권 구매를 처리할 수 없을 때. 화면에 그대로 보여 줄 메시지와 HTTP 상태 */
public class EntryException extends RuntimeException {

    private final HttpStatus status;

    public EntryException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
