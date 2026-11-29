package com.popcon.funding.service;

import org.springframework.http.HttpStatus;

/** [F] 화면에 그대로 보여 줄 메시지가 있는 펀딩 오류. 런타임 예외라 서비스 트랜잭션을 롤백한다 */
public class FundingException extends RuntimeException {
    private final HttpStatus status;

    public FundingException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }

    static FundingException badRequest(String message) {
        return new FundingException(HttpStatus.BAD_REQUEST, message);
    }

    static FundingException notFound() {
        return new FundingException(HttpStatus.NOT_FOUND, "펀딩을 찾을 수 없어요.");
    }

    static FundingException conflict(String message) {
        return new FundingException(HttpStatus.CONFLICT, message);
    }

    static FundingException forbidden(String message) {
        return new FundingException(HttpStatus.FORBIDDEN, message);
    }
}
