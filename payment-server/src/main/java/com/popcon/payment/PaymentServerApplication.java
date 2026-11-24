package com.popcon.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * [T-07] 결제 서버.
 * - payment 프로필: PG 테스트 승인, 승인 기록, 아웃박스 발행, 결과 불명확 건 재확인
 * - mock-pg 프로필: 외부 PG 대역 (부하 테스트용)
 */
@SpringBootApplication
public class PaymentServerApplication {
    public static void main(String[] args) {
        SpringApplication.run(PaymentServerApplication.class, args);
    }
}
