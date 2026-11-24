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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 모의 PG (부하 테스트 전용). 실제 PG처럼 주문 키(orderKey) 기준으로 한 번만 승인하고, 나중에 결과를 다시 조회할 수 있다.
 * 부분 취소는 취소 키(cancelKey) 기준으로 한 번만 처리하고, 취소 합계가 승인 금액을 넘으면 거절한다.
 * 장애 흉내 (POST /mock-pg/admin/settings):
 * - latencyMs: 승인 응답 지연. 승인 기록을 먼저 남기고 기다리므로, 이 사이에 결제 서버를 끄면
 *   "PG 승인 직후 결제 서버가 DB 저장 전에 꺼짐"을 재현할 수 있다
 * - declineRate: 거절 비율 (0~1)
 * - dropResponseRate: 승인은 하고 응답만 잃어버리는 비율 (0~1). 결제 서버는 시간 초과로 결과 불명확이 된다
 * - cancelFailRate: 취소(환불) 실패 비율 (0~1). 결제 서버의 환불 재시도를 확인할 때 쓴다
 * 상태는 메모리에만 있어서 이 컨테이너를 다시 띄우면 사라진다. 그래서 기록에 없는 주문의 취소는
 * "재시작 전에 승인된 결제"로 보고 받아 준다 (실제 PG는 이렇게 하지 않는다).
 */
@RestController
@Profile("mock-pg")
public class MockPgController {
    private static final Logger log = LoggerFactory.getLogger(MockPgController.class);
    private static final long DROP_SLEEP_MILLIS = 8_000;

    public record ConfirmRequest(String orderKey, int amount) {}

    public record CancelRequest(String cancelKey, int amount) {}

    public record Settings(long latencyMs, double declineRate, double dropResponseRate, double cancelFailRate) {}

    private record Payment(String status, String tid, int amount, String message) {}

    private final Map<String, Payment> payments = new ConcurrentHashMap<>();
    /** 취소 키 → 취소 거래 ID. 같은 취소를 두 번 처리하지 않는다 */
    private final Map<String, String> cancels = new ConcurrentHashMap<>();
    private final Map<String, Integer> cancelledAmount = new ConcurrentHashMap<>();
    private volatile Settings settings = new Settings(150, 0, 0, 0);

    @PostMapping("/mock-pg/v1/payments/confirm")
    public Map<String, Object> confirm(@RequestBody ConfirmRequest request) throws InterruptedException {
        Settings now = settings;
        Payment payment = payments.computeIfAbsent(request.orderKey(), key -> decide(request.amount(), now));
        Thread.sleep(now.latencyMs());
        if (ThreadLocalRandom.current().nextDouble() < now.dropResponseRate()) {
            log.info("[mock-pg] 승인 후 응답 유실 흉내 order={}", request.orderKey());
            Thread.sleep(DROP_SLEEP_MILLIS);
        }
        return body(request.orderKey(), payment);
    }

    @GetMapping("/mock-pg/v1/payments/{orderKey}")
    public ResponseEntity<Map<String, Object>> inquire(@PathVariable("orderKey") String orderKey) {
        Payment payment = payments.get(orderKey);
        if (payment == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("status", "NOT_FOUND"));
        }
        return ResponseEntity.ok(body(orderKey, payment));
    }

    @PostMapping("/mock-pg/v1/payments/{orderKey}/cancel")
    public synchronized ResponseEntity<Map<String, Object>> cancel(@PathVariable("orderKey") String orderKey,
                                                                  @RequestBody CancelRequest request) {
        String done = cancels.get(request.cancelKey());
        if (done != null) return ResponseEntity.ok(cancelBody(done));
        if (ThreadLocalRandom.current().nextDouble() < settings.cancelFailRate()) {
            log.info("[mock-pg] 취소 실패 흉내 order={} cancel={}", orderKey, request.cancelKey());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("status", "ERROR", "message", "모의 PG 취소 일시 오류"));
        }
        Payment payment = payments.get(orderKey);
        if (payment != null) {
            if (!"APPROVED".equals(payment.status())) {
                return ResponseEntity.badRequest().body(Map.of("status", "REJECTED", "message", "승인되지 않은 결제"));
            }
            int after = cancelledAmount.getOrDefault(orderKey, 0) + request.amount();
            if (after > payment.amount()) {
                return ResponseEntity.badRequest().body(Map.of("status", "REJECTED", "message", "취소 금액이 결제 금액을 넘음"));
            }
            cancelledAmount.put(orderKey, after);
        }
        String cancelTid = "mock-cancel-" + UUID.randomUUID();
        cancels.put(request.cancelKey(), cancelTid);
        log.info("[mock-pg] 부분 취소 order={} cancel={} amount={}", orderKey, request.cancelKey(), request.amount());
        return ResponseEntity.ok(cancelBody(cancelTid));
    }

    @PostMapping("/mock-pg/admin/settings")
    public Settings update(@RequestBody Settings next) {
        settings = next;
        log.info("[mock-pg] 설정 변경 {}", next);
        return next;
    }

    @GetMapping("/mock-pg/admin/settings")
    public Map<String, Object> current() {
        return Map.of("settings", settings, "payments", payments.size(), "cancels", cancels.size());
    }

    private static Payment decide(int amount, Settings settings) {
        String tid = "mock-" + UUID.randomUUID();
        if (ThreadLocalRandom.current().nextDouble() < settings.declineRate()) {
            return new Payment("DECLINED", tid, amount, "테스트 카드 한도 초과");
        }
        return new Payment("APPROVED", tid, amount, null);
    }

    private static Map<String, Object> body(String orderKey, Payment payment) {
        var body = new LinkedHashMap<String, Object>();
        body.put("orderKey", orderKey);
        body.put("status", payment.status());
        body.put("tid", payment.tid());
        body.put("amount", payment.amount());
        body.put("message", payment.message());
        return body;
    }

    private static Map<String, Object> cancelBody(String cancelTid) {
        return Map.of("status", "CANCELLED", "cancelTid", cancelTid);
    }
}
