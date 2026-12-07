package com.popcon.payment.service;

import com.popcon.payment.mapper.PaymentMapper;
import com.popcon.payment.mapper.PaymentMapper.PaymentRow;
import com.popcon.payment.pg.PgClient;
import com.popcon.payment.pg.PgClient.PgResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * [T-07][T-21][F][B-04][P] 결제 승인 흐름 (예매·양도·펀딩 후원·숙소 예약·입장권 공통).
 * 0) 결제 준비: 주문 키·금액을 화면에 알려 준다 (토스는 이 값으로 결제창을 열고, 인증이 끝나면 paymentKey를 돌려준다)
 * 1) REQUESTED 기록 커밋 → 2) PG 승인 요청(트랜잭션 밖) → 3) 결과 + 아웃박스 커밋.
 * 2)에서 응답을 못 받거나 3) 전에 서버가 꺼지면, 재확인 스케줄러가 주문 키로 PG에 결과를 다시 묻는다.
 * 결과가 불명확한 동안 결제 기록이 REQUESTED/UNKNOWN으로 남아 있어 메인 앱은 좌석을 재판매하지 않는다.
 * 요청 후 MAX_UNRESOLVED가 지나도 정해지지 않은 결제는 마지막으로 한 번 더 묻고, 그래도 모르면 오류 로그를 한 번 남기고
 * 자동 재확인을 멈춘다 (상태는 그대로, 관리자 확인 대상).
 */
@Service
@Profile("payment")
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    /**
     * 승인 한 번의 최대 소요 시간(토스: 승인 13초 + 거절 뒤 조회 13초 = 약 26초, TossPgClient.MAX_CONFIRM_DURATION)보다
     * 충분히 긴 시간이 지난 건만 재확인한다 → 진행 중인 승인과 겹쳐 같은 결제를 다시 승인하지 않는다.
     * TODO(확인 필요): 기능설계서 9장에 없는 값
     */
    static final int RECHECK_AFTER_SECONDS = 40;
    /** TODO(확인 필요): 기능설계서 9장에 없는 값. 결과 불명확 결제를 자동으로 재확인하는 최대 시간 (결제 요청 시각부터) */
    static final Duration MAX_UNRESOLVED = Duration.ofMinutes(30);
    static final int RECHECK_BATCH_SIZE = 50;

    private final PaymentWriter writer;
    private final PaymentMapper paymentMapper;
    private final PgClient pgClient;

    /** 테스트 환경 전용: PG 없이 승인으로 처리하는 결제 건너뛰기. 기본 꺼짐 (POPCON_PAYMENT_ALLOW_SKIP) */
    @Value("${popcon.payment.allow-skip:false}")
    private boolean allowSkip;

    public PaymentService(PaymentWriter writer, PaymentMapper paymentMapper, PgClient pgClient) {
        this.writer = writer;
        this.paymentMapper = paymentMapper;
        this.pgClient = pgClient;
    }

    /** 결제창에 넘길 값. paymentStatus가 있으면 이미 결제가 시작된 주문이라 결제창을 열지 않는다 */
    public record Checkout(String provider, String clientKey, String orderKey, int amount, String orderName,
                           String paymentStatus) {}

    public Checkout checkout(OrderType orderType, long orderId, long memberId) {
        PaymentWriter.Prepared prepared = writer.prepare(orderType, orderId, memberId);
        PaymentWriter.Order order = prepared.order();
        return new Checkout(pgClient.provider(), pgClient.clientKey(), order.orderKey(), order.amount(),
                orderType.orderName(), prepared.existing() == null ? null : prepared.existing().status());
    }

    /**
     * [T-07] 테스트 환경 전용 결제 건너뛰기. PG를 부르지 않고 승인으로 기록한다.
     * 승인 결과는 일반 결제와 같은 아웃박스 메시지로 나가므로 메인 앱의 예매 확정 흐름은 그대로다.
     */
    public String skip(OrderType orderType, long orderId, long memberId) {
        if (!allowSkip) {
            throw new PaymentException(HttpStatus.FORBIDDEN, "이 환경에서는 결제를 건너뛸 수 없어요.");
        }
        PaymentWriter.Begin begin = writer.begin(orderType, orderId, memberId, null, null, null);
        PaymentRow payment = begin.payment();
        if (begin.started()) {
            writer.complete(payment, true, null, null);
            log.info("[T-07] 결제 건너뛰기(테스트)로 승인 처리 order={}", PaymentWriter.orderKey(payment));
        }
        PaymentRow now = paymentMapper.findPaymentById(payment.paymentId());
        return now == null ? "UNKNOWN" : now.status();
    }

    /** @return 지금의 결제 상태 (REQUESTED / UNKNOWN / APPROVED / FAILED) */
    public String pay(OrderType orderType, long orderId, long memberId, String paymentKey, String orderKey, Integer amount) {
        boolean noKey = paymentKey == null || paymentKey.isBlank();
        if (pgClient.requiresPaymentKey() && noKey && paymentMapper.findPayment(orderType.name(), orderId) == null) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "결제창에서 결제를 마친 뒤 승인할 수 있어요.");
        }
        // payment.pg_tid가 VARCHAR(64)라 더 긴 결제 키는 저장할 수 없다
        // TODO(확인 필요): 토스 paymentKey 최대 길이는 200자. 64자를 넘는 키가 실제로 오면 컬럼 확장을 스키마 담당자에게 요청
        if (!noKey && paymentKey.length() > 64) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "결제 키 형식이 올바르지 않아요.");
        }
        PaymentWriter.Begin begin = writer.begin(orderType, orderId, memberId, noKey ? null : paymentKey, orderKey, amount);
        PaymentRow payment = begin.payment();
        if (!begin.started()) return payment.status();
        String key = PaymentWriter.orderKey(payment);
        try {
            apply(payment, pgClient.confirm(key, paymentKey, payment.amount()));
        } catch (RuntimeException e) {
            log.warn("[T-07] PG 응답 불명확 order={} : {}", key, e.getMessage());
            writer.markUnknown(payment.paymentId());
        }
        PaymentRow now = paymentMapper.findPaymentById(payment.paymentId());
        return now == null ? "UNKNOWN" : now.status();
    }

    @Scheduled(fixedDelay = 5_000, initialDelay = 5_000)
    public void recheckUnresolved() {
        LocalDateTime now = LocalDateTime.now(PaymentWriter.ZONE);
        LocalDateTime giveUpBefore = now.minus(MAX_UNRESOLVED);
        for (PaymentRow payment : paymentMapper.findUnresolved(now.minusSeconds(RECHECK_AFTER_SECONDS), giveUpBefore,
                RECHECK_BATCH_SIZE)) {
            // 정해지지 않은 건도 수정 시각을 올려, PG 오류가 계속돼도 같은 건만 앞에 남지 않고 다른 건이 차례를 받는다
            if (!recheck(payment)) paymentMapper.touchUnresolved(payment.paymentId(), MAX_UNRESOLVED.toSeconds());
        }
        for (PaymentRow payment : paymentMapper.findExpiredUnresolved(giveUpBefore, MAX_UNRESOLVED.toSeconds(),
                RECHECK_BATCH_SIZE)) {
            if (recheck(payment)) continue;
            // 다시 고르지 않게 표시한다 → 로그는 건마다 한 번
            paymentMapper.markGivenUp(payment.paymentId(), MAX_UNRESOLVED.toSeconds());
            log.error("[T-07] 결제 결과를 {}분 동안 정하지 못해 자동 재확인을 멈춤, 관리자 확인 필요 paymentId={} order={} status={}",
                    MAX_UNRESOLVED.toMinutes(), payment.paymentId(), PaymentWriter.orderKey(payment), payment.status());
        }
    }

    /** @return 결과를 정했으면 true (다른 경로가 먼저 정한 경우 포함). PG가 아직 처리 중이거나 묻지 못했으면 false */
    private boolean recheck(PaymentRow payment) {
        String key = PaymentWriter.orderKey(payment);
        try {
            PgResult result = pgClient.inquire(key, payment.pgTid());
            if (result.status() == PgClient.Status.AUTHORIZED) {
                // 고객 인증은 끝났는데 승인 요청이 PG에 닿지 못했다 → 같은 결제 키로 승인을 다시 요청한다
                result = pgClient.confirm(key, result.paymentKey(), payment.amount());
            }
            if (result.status() == PgClient.Status.NOT_FOUND) {
                // PG가 요청을 받은 적이 없다 → 돈이 나가지 않았으므로 실패로 닫고 좌석을 반환하게 한다
                writer.complete(payment, false, null, "PG에 승인 요청 기록 없음");
                log.info("[T-07] 재확인: PG 기록 없음 → 실패 처리 order={}", key);
                return true;
            }
            if (apply(payment, result)) {
                log.info("[T-07] 재확인으로 결과 확정 order={} status={}", key, result.status());
            }
            return result.status() == PgClient.Status.APPROVED || result.status() == PgClient.Status.DECLINED;
        } catch (RuntimeException e) {
            log.warn("[T-07] 재확인 실패, 다음에 다시 시도 order={} : {}", key, e.getMessage());
            return false;
        }
    }

    private boolean apply(PaymentRow payment, PgResult result) {
        return switch (result.status()) {
            case APPROVED -> writer.complete(payment, true, result.tid(), null);
            case DECLINED -> writer.complete(payment, false, result.tid(), result.message());
            // PG가 아직 처리 중이면 결과를 정하지 않고 다음 재확인을 기다린다 (MAX_UNRESOLVED까지)
            case PROCESSING, AUTHORIZED, NOT_FOUND -> false;
        };
    }
}
