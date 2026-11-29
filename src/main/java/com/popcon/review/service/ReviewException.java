package com.popcon.review.service;

import org.springframework.http.HttpStatus;

/** [C] 리뷰·신고 요청을 처리할 수 없을 때. 화면에 그대로 보여 줄 메시지와 HTTP 상태를 담는다 */
public class ReviewException extends RuntimeException {

    private final HttpStatus status;

    public ReviewException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
