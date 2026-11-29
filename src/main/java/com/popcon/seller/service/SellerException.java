package com.popcon.seller.service;

import org.springframework.http.HttpStatus;

/** [E] 화면에 그대로 보여 줄 메시지가 있는 판매처·상품 오류 */
public class SellerException extends RuntimeException {
    private final HttpStatus status;

    public SellerException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
