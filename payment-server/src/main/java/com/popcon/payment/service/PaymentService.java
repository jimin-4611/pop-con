package com.popcon.payment.service;

import com.popcon.payment.mapper.PaymentMapper;
import com.popcon.payment.mapper.PaymentMapper.PaymentRow;
import com.popcon.payment.pg.PgClient;
import com.popcon.payment.pg.PgClient.PgResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * [T-07] 결제 승인 흐름.
 * 1) REQUESTED 기록 커밋 → 2) PG 승인 요청(트랜잭션 밖) → 3) 결과 + 아웃박스 커밋.
 * 2)에서 응답을 못 받거나 3) 전에 서버가 꺼지면, 재확인 스케줄러가 저장해 둔 주문 ID로 PG에 결과를 다시 묻는다.
 * 결과가 불명확한 동안 결제 기록이 REQUESTED/UNKNOWN으로 남아 있어 메인 앱은 좌석을 재판매하지 않는다.
 */
@Service
@Profile("payment")
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    /** PG 응답 대기(5초)보다 충분히 긴 시간이 지난 건만 재확인한다 → 진행 중인 요청과 겹치지 않는다 */
    private static final int RECHECK_AFTER_SECONDS = 15;

    private final PaymentWriter writer;
    private final PaymentMapper paymentMapper;
    private final PgClient pgClient;

    public PaymentService(PaymentWriter writer, PaymentMapper paymentMapper, PgClient pgClient) {
        this.writer = writer;
        this.paymentMapper = paymentMapper;
        this.pgClient = pgClient;
    }

    /** @return 지금의 결제 상태 (REQUESTED / UNKNOWN / APPROVED / FAILED) */
    public String pay(long orderId, long memberId) {
        PaymentWriter.Begin begin = writer.begin(orderId, memberId);
        if (!begin.started()) return begin.payment().status();
        PaymentRow payment = begin.payment();
        try {
            PgResult result = pgClient.confirm(orderId, payment.amount());
            apply(payment, result);
        } catch (RuntimeException e) {
            log.warn("[T-07] PG 응답 불명확 orderId={} : {}", orderId, e.getMessage());
            writer.markUnknown(orderId);
        }
        PaymentRow now = paymentMapper.findPayment(orderId);
        return now == null ? "UNKNOWN" : now.status();
    }

    @Scheduled(fixedDelay = 5_000, initialDelay = 5_000)
    public void recheckUnresolved() {
        LocalDateTime before = LocalDateTime.now(PaymentWriter.ZONE).minusSeconds(RECHECK_AFTER_SECONDS);
        for (PaymentRow payment : paymentMapper.findUnresolved(before, 50)) {
            try {
                PgResult result = pgClient.inquire(payment.orderId());
                if (result.status() == PgClient.Status.NOT_FOUND) {
                    // PG가 요청을 받은 적이 없다 → 돈이 나가지 않았으므로 실패로 닫고 좌석을 반환하게 한다
                    writer.complete(payment, false, null, "PG에 승인 요청 기록 없음");
                    log.info("[T-07] 재확인: PG 기록 없음 → 실패 처리 orderId={}", payment.orderId());
                } else if (apply(payment, result)) {
                    log.info("[T-07] 재확인으로 결과 확정 orderId={} status={}", payment.orderId(), result.status());
                }
            } catch (RuntimeException e) {
                log.warn("[T-07] 재확인 실패, 다음에 다시 시도 orderId={} : {}", payment.orderId(), e.getMessage());
            }
        }
    }

    private boolean apply(PaymentRow payment, PgResult result) {
        return switch (result.status()) {
            case APPROVED -> writer.complete(payment, true, result.tid(), null);
            case DECLINED -> writer.complete(payment, false, result.tid(), result.message());
            // PG가 아직 처리 중이면 결과를 정하지 않고 다음 재확인을 기다린다
            case PROCESSING, NOT_FOUND -> false;
        };
    }
}
