package com.popcon.recommend.service;

import org.springframework.http.HttpStatus;

/** [R] 추천·관심사·취향 월드컵의 사용자용 오류. 화면에는 {"message": ...}로 나간다 (RecommendExceptionAdvice) */
public class RecommendException extends RuntimeException {

    private final HttpStatus status;

    public RecommendException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
