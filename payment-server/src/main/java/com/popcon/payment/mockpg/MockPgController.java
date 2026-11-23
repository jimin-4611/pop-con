package com.popcon.payment.mockpg;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 모의 PG (부하 테스트 전용). 실제 PG처럼 orderId 기준으로 한 번만 승인하고, 나중에 결과를 다시 조회할 수 있다.
 * 장애 흉내 (POST /mock-pg/admin/settings):
 * - latencyMs: 승인 응답 지연. 승인 기록을 먼저 남기고 기다리므로, 이 사이에 결제 서버를 끄면
 *   "PG 승인 직후 결제 서버가 DB 저장 전에 꺼짐"을 재현할 수 있다
 * - declineRate: 거절 비율 (0~1)
 * - dropResponseRate: 승인은 하고 응답만 잃어버리는 비율 (0~1). 결제 서버는 시간 초과로 결과 불명확이 된다
 * 상태는 메모리에만 있어서 이 컨테이너를 다시 띄우면 사라진다.
 */
@RestController
@Profile("mock-pg")
public class MockPgController {
    private static final Logger log = LoggerFactory.getLogger(MockPgController.class);
    private static final long DROP_SLEEP_MILLIS = 8_000;

    public record ConfirmRequest(long orderId, int amount) {}

    public record Settings(long latencyMs, double declineRate, double dropResponseRate) {}

    private record Payment(String status, String tid, int amount, String message) {}

    private final Map<Long, Payment> payments = new ConcurrentHashMap<>();
    private volatile Settings settings = new Settings(150, 0, 0);

    @PostMapping("/mock-pg/v1/payments/confirm")
    public Map<String, Object> confirm(@RequestBody ConfirmRequest request) throws InterruptedException {
        Settings now = settings;
        Payment payment = payments.computeIfAbsent(request.orderId(), id -> decide(request.amount(), now));
        Thread.sleep(now.latencyMs());
        if (ThreadLocalRandom.current().nextDouble() < now.dropResponseRate()) {
            log.info("[mock-pg] 승인 후 응답 유실 흉내 orderId={}", request.orderId());
            Thread.sleep(DROP_SLEEP_MILLIS);
        }
        return body(request.orderId(), payment);
    }

    @GetMapping("/mock-pg/v1/payments/{orderId}")
    public ResponseEntity<Map<String, Object>> inquire(@PathVariable("orderId") long orderId) {
        Payment payment = payments.get(orderId);
        if (payment == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("status", "NOT_FOUND"));
        }
        return ResponseEntity.ok(body(orderId, payment));
    }

    @PostMapping("/mock-pg/admin/settings")
    public Settings update(@RequestBody Settings next) {
        settings = next;
        log.info("[mock-pg] 설정 변경 {}", next);
        return next;
    }

    @GetMapping("/mock-pg/admin/settings")
    public Map<String, Object> current() {
        return Map.of("settings", settings, "payments", payments.size());
    }

    private static Payment decide(int amount, Settings settings) {
        String tid = "mock-" + UUID.randomUUID();
        if (ThreadLocalRandom.current().nextDouble() < settings.declineRate()) {
            return new Payment("DECLINED", tid, amount, "테스트 카드 한도 초과");
        }
        return new Payment("APPROVED", tid, amount, null);
    }

    private static Map<String, Object> body(long orderId, Payment payment) {
        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("orderId", orderId);
        body.put("status", payment.status());
        body.put("tid", payment.tid());
        body.put("amount", payment.amount());
        body.put("message", payment.message());
        return body;
    }
}
