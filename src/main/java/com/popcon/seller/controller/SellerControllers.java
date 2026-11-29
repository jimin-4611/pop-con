package com.popcon.seller.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.seller.service.SellerException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** [E] 판매처 API 공통: 오류를 {"message": ...}로 돌려주고, 로그인 회원 ID를 꺼낸다 */
@RestControllerAdvice(basePackages = "com.popcon.seller")
public class SellerControllers {

    @ExceptionHandler(SellerException.class)
    public ResponseEntity<Map<String, String>> handle(SellerException e) {
        return ResponseEntity.status(e.getStatus()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", e.getMessage()));
    }

    static long memberId(LoginMember member) {
        if (member == null) throw new SellerException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }

    /** 상태를 바꾸는 요청. 정지 회원은 SuspendedMemberInterceptor가 먼저 막지만 한 번 더 본다 */
    static long activeMemberId(LoginMember member) {
        long memberId = memberId(member);
        if (member.isSuspended()) throw new SellerException(HttpStatus.FORBIDDEN, "정지된 계정은 찜을 바꿀 수 없어요.");
        return memberId;
    }
}
