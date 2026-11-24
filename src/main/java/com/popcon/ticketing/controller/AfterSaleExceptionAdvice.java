package com.popcon.ticketing.controller;

import com.popcon.ticketing.service.BookingException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** [T-09][T-10][T-16][T-21] 예매 후 기능 API의 사용자용 오류를 {"message": ...}로 돌려준다 */
@RestControllerAdvice(assignableTypes = {MyTicketingController.class, PartnerCheckinController.class})
@Profile("cluster")
public class AfterSaleExceptionAdvice {

    @ExceptionHandler(BookingException.class)
    public ResponseEntity<Map<String, String>> handle(BookingException e) {
        return ResponseEntity.status(e.getStatus()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", e.getMessage()));
    }
}
