package com.popcon.payment.service;

import com.popcon.payment.mapper.RefundMapper;
import com.popcon.payment.mapper.RefundMapper.RefundRow;
import com.popcon.payment.pg.PgClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * [T-10][T-21][T-22] 환불 처리. 메인 앱이 남긴 환불 요청(payment_refund REQUESTED)을 건별로 PG에 부분 취소한다.
 * - 한 건이 실패해도 나머지는 계속 처리하고, 실패한 건은 REQUESTED로 남아 다음 실행에서 다시 시도한다.
 * - PG 취소의 멱등 키는 환불 ID라서, 취소는 됐는데 DONE 저장 전에 꺼져도 다시 불러 같은 결과를 받는다.
 * - 0원 환불(수수료가 전부인 경우)은 PG를 부르지 않고 끝낸다.
 * TODO(확인 필요): 여러 번 실패한 환불을 관리자에게 알리는 기준 (T-23 결제 대사)
 */
@Service
@Profile("payment")
public class RefundProcessor {
    private static final Logger log = LoggerFactory.getLogger(RefundProcessor.class);
    private static final int BATCH_SIZE = 20;

    private final RefundMapper refundMapper;
    private final PgClient pgClient;

    public RefundProcessor(RefundMapper refundMapper, PgClient pgClient) {
        this.refundMapper = refundMapper;
        this.pgClient = pgClient;
    }

    @Scheduled(fixedDelay = 2_000, initialDelay = 4_000)
    @Transactional
    public void processRequested() {
        List<RefundRow> rows = refundMapper.lockRequested(BATCH_SIZE);
        for (RefundRow row : rows) {
            try {
                String cancelTid = row.amount() == 0 ? null : pgClient.cancel(
                        PaymentWriter.orderKey(row.orderType(), row.orderId(), row.orderCreatedAt()),
                        row.pgTid(), "RF-" + row.refundId(), row.amount());
                refundMapper.markDone(row.refundId(), cancelTid);
                log.info("[T-10] 환불 완료 refundId={} amount={}", row.refundId(), row.amount());
            } catch (RuntimeException e) {
                refundMapper.markFailed(row.refundId(), e.getClass().getSimpleName() + ": " + e.getMessage());
                log.warn("[T-10] 환불 실패, 다음 실행에서 재시도 refundId={} attempt={} : {}",
                        row.refundId(), row.attemptCount() + 1, e.getMessage());
            }
        }
    }
}
