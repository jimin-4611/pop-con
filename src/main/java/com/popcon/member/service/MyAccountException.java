package com.popcon.member.service;

import org.springframework.http.HttpStatus;

/**
 * [M-05] 내 정보 변경·탈퇴를 할 수 없을 때. 화면에 그대로 보여 줄 문구와 HTTP 상태,
 * 입력 칸 오류라면 칸 이름(field)을 담는다.
 */
public class MyAccountException extends RuntimeException {

    private final HttpStatus status;
    private final String field;

    public MyAccountException(HttpStatus status, String message) {
        this(status, null, message);
    }

    public MyAccountException(HttpStatus status, String field, String message) {
        super(message);
        this.status = status;
        this.field = field;
    }

    public HttpStatus getStatus() {
        return status;
    }

    /** 오류가 난 입력 칸 이름. 칸과 관계없는 오류면 null */
    public String getField() {
        return field;
    }
}
