package com.popcon.stay.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.member.service.AdminActionException;
import com.popcon.stay.service.StayException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** [B] 숙소 API 공통: 오류를 {"message": ...}로 돌려주고, 로그인 회원 ID를 꺼낸다 */
@RestControllerAdvice(basePackages = "com.popcon.stay")
public class StayControllers {

    @ExceptionHandler(StayException.class)
    public ResponseEntity<Map<String, String>> handle(StayException e) {
        return ResponseEntity.status(e.getStatus()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(AdminActionException.class)
    public ResponseEntity<Map<String, String>> handle(AdminActionException e) {
        return ResponseEntity.status(e.getStatus()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", e.getMessage()));
    }

    static long memberId(LoginMember member) {
        if (member == null) throw new StayException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }

    static Long adminId(LoginMember member) {
        return member == null ? null : member.getMemberId();
    }
}
