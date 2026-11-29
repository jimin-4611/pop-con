package com.popcon.funding.controller;

import com.popcon.funding.service.FundingException;
import com.popcon.member.service.AdminActionException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;

/** [F] 펀딩 API의 사용자용 오류를 {"message": ...}로 돌려준다 (이 패키지 컨트롤러만) */
@RestControllerAdvice(basePackageClasses = FundingExceptionAdvice.class)
public class FundingExceptionAdvice {

    @ExceptionHandler(FundingException.class)
    public ResponseEntity<Map<String, String>> funding(FundingException e) {
        return body(e.getStatus(), e.getMessage());
    }

    @ExceptionHandler(AdminActionException.class)
    public ResponseEntity<Map<String, String>> admin(AdminActionException e) {
        return body(e.getStatus(), e.getMessage());
    }

    /** 날짜 형식이 틀렸거나 숫자 자리에 글자가 온 요청 */
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, String>> unreadable() {
        return body(HttpStatus.BAD_REQUEST, "입력 형식을 확인해 주세요.");
    }

    private static ResponseEntity<Map<String, String>> body(HttpStatus status, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("message", message));
    }
}
