package com.popcon.waitlist.controller;

import com.popcon.ticketing.service.BookingException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** [W][L] 대기열·추첨 API의 사용자용 오류를 {"message": ...}로 돌려준다 (티켓팅 API와 같은 모양) */
@RestControllerAdvice(basePackages = {"com.popcon.waitlist", "com.popcon.lottery"})
@Profile("cluster")
public class WaitlistLotteryExceptionAdvice {

    @ExceptionHandler(BookingException.class)
    public ResponseEntity<Map<String, String>> handle(BookingException e) {
        return ResponseEntity.status(e.getStatus()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> unreadable() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).cacheControl(CacheControl.noStore())
                .body(Map.of("message", "입력값을 확인해 주세요."));
    }
}
