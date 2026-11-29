package com.popcon.ticketbook.service;

import org.springframework.http.HttpStatus;

/** [H-01][H-02][H-04] 티켓북·결산 요청을 처리할 수 없을 때. 화면에 그대로 보여 줄 문구와 HTTP 상태 */
public class TicketbookException extends RuntimeException {

    private final HttpStatus status;

    public TicketbookException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
