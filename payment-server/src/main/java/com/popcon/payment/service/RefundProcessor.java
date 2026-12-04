package com.popcon.payment.service;

import com.popcon.payment.mapper.RefundMapper;
import com.popcon.payment.mapper.RefundMapper.RefundRow;
import com.popcon.payment.pg.PgClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * [T-10][T-21][T-22][F][B-05] 환불 처리 (예매 취소, 양도, 펀딩 후원 취소·펀딩 실패, 숙소 예약 취소). 메인 앱이 남긴 환불 요청(payment_refund REQUESTED)을 건별로 PG에 부분 취소한다.
 * - 한 건이 실패해도 나머지는 계속 처리하고, 실패한 건은 REQUESTED로 남아 간격을 두 배씩 늘려 다시 시도한다.
 *   늘 실패하는 건이 앞에 쌓여도 뒤의 환불이 막히지 않고, 같은 건으로 PG를 2초마다 부르지 않는다.
 * - MAX_ATTEMPTS번 실패한 건은 더 부르지 않고 REQUESTED로 남긴다 (관리자 확인 대상, 오류 로그).
 * - PG 거래 ID가 없는 결제(결제 건너뛰기로 승인한 테스트 결제)는 PG에 낸 돈이 없으므로 PG를 부르지 않고 끝낸다.
 * - PG 취소의 멱등 키는 환불 ID라서, 취소는 됐는데 DONE 저장 전에 꺼져도 다시 불러 같은 결과를 받는다.
 * - 0원 환불(수수료가 전부인 경우)은 PG를 부르지 않고 끝낸다.
 * - 한 건마다 따로 트랜잭션: 잠금(SKIP LOCKED)·커넥션은 PG 호출 한 번 동안만 잡고, DONE은 그 건이 끝나면 바로 커밋한다.
 *   묶음 전체를 한 트랜잭션으로 하면 PG가 느릴 때 수십 건의 PG 호출 동안 잠금을 쥐고, 중간에 꺼지면 이미 취소된 건의 DONE도 되돌아간다.
 * TODO(확인 필요): PG 호출을 트랜잭션 밖으로 완전히 빼려면 payment_refund.status에 처리 중(PROCESSING) 값이 필요하다
 *                  (chk_refund_status가 REQUESTED/DONE만 허용). 스키마 담당자 결정 필요.
 * TODO(확인 필요): 여러 번 실패한 환불을 관리자에게 알리는 기준 (T-23 결제 대사)
 */
@Service
@Profile("payment")
public class RefundProcessor {
    private static final Logger log = LoggerFactory.getLogger(RefundProcessor.class);
    private static final int BATCH_SIZE = 20;
    /** TODO(확인 필요): 기능설계서 9장에 없는 값. 2초에서 시작해 두 배씩, 12번째 실패까지 약 2시간 16분 */
    static final int RETRY_BASE_SECONDS = 2;
    static final int MAX_ATTEMPTS = 12;

    private final RefundMapper refundMapper;
    private final PgClient pgClient;
    private final TransactionTemplate transactions;

    public RefundProcessor(RefundMapper refundMapper, PgClient pgClient, PlatformTransactionManager transactionManager) {
        this.refundMapper = refundMapper;
        this.pgClient = pgClient;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelay = 2_000, initialDelay = 4_000)
    public void processRequested() {
        long afterId = 0;
        for (int i = 0; i < BATCH_SIZE; i++) {
            long cursor = afterId;
            Long processed = transactions.execute(status -> processNext(cursor));
            if (processed == null) return;
            // 실패해 REQUESTED로 남은 건을 이번 실행에서 다시 집지 않게 ID 순서로 넘어간다
            afterId = processed;
        }
    }

    /** @return 처리한 환불 ID, 처리할 건이 없으면 null */
    private Long processNext(long afterId) {
        List<RefundRow> rows = refundMapper.lockRequested(afterId, 1, RETRY_BASE_SECONDS, MAX_ATTEMPTS);
        if (rows.isEmpty()) return null;
        RefundRow row = rows.getFirst();
        try {
            if (row.amount() > 0 && row.pgTid() == null) {
                // 토스·모의 PG 승인은 늘 거래 ID를 남긴다. 없는 것은 PG를 거치지 않은 결제 건너뛰기(테스트) 승인이다
                refundMapper.markDone(row.refundId(), null);
                log.warn("[T-10] PG 거래가 없는 결제라 PG 취소 없이 환불 완료 처리 refundId={} amount={}",
                        row.refundId(), row.amount());
                return row.refundId();
            }
            String cancelTid = row.amount() == 0 ? null : pgClient.cancel(
                    PaymentWriter.orderKey(OrderType.valueOf(row.orderType()), row.orderId(), row.orderCreatedAt()),
                    row.pgTid(), "RF-" + row.refundId(), row.amount());
            refundMapper.markDone(row.refundId(), cancelTid);
            log.info("[T-10] 환불 완료 refundId={} amount={}", row.refundId(), row.amount());
        } catch (RuntimeException e) {
            refundMapper.markFailed(row.refundId(), e.getClass().getSimpleName() + ": " + e.getMessage());
            int attempts = row.attemptCount() + 1;
            if (attempts >= MAX_ATTEMPTS) {
                log.error("[T-10] 환불이 {}번 실패해 자동 재시도를 멈춤, 관리자 확인 필요 refundId={} amount={} : {}",
                        attempts, row.refundId(), row.amount(), e.getMessage());
            } else {
                log.warn("[T-10] 환불 실패, 간격을 두고 재시도 refundId={} attempt={} : {}",
                        row.refundId(), attempts, e.getMessage());
            }
        }
        return row.refundId();
    }
}
