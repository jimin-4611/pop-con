package com.popcon.payment.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [T-10][T-21] 환불 요청 처리. 요청은 메인 앱이 예매 취소·양도와 같은 트랜잭션에 넣는다 */
@Mapper
public interface RefundMapper {

    /** pgTid: 환불할 결제의 PG 거래 ID (토스 paymentKey) */
    record RefundRow(long refundId, String orderType, long orderId, int amount, int attemptCount, String pgTid,
                     LocalDateTime orderCreatedAt) {}

    /** 한 번도 시도하지 않은 처리 대기 환불 (refund_id가 afterId보다 큰 것부터). 결제 서버를 여러 대 띄워도 같은 건을 동시에 집지 않게 SKIP LOCKED */
    List<RefundRow> lockFresh(@Param("afterId") long afterId, @Param("limit") int limit);

    /**
     * 실패한 환불 중 다시 부를 때가 된 것 (retryBaseSeconds × (2^실패 횟수 − 1)), 실패 횟수가 적은 것부터.
     * maxAttempts번 실패한 건과 excludeIds(이번 실행에서 이미 다룬 건)는 뺀다
     */
    List<RefundRow> lockRetry(@Param("excludeIds") List<Long> excludeIds, @Param("limit") int limit,
                              @Param("retryBaseSeconds") int retryBaseSeconds, @Param("maxAttempts") int maxAttempts);

    /** 재시도를 다 써 자동 처리가 멈춘 REQUESTED 환불 수 */
    int countExhausted(@Param("maxAttempts") int maxAttempts);

    List<Long> findExhaustedIds(@Param("maxAttempts") int maxAttempts, @Param("limit") int limit);

    int markDone(@Param("refundId") long refundId, @Param("pgCancelTid") String pgCancelTid);

    int markFailed(@Param("refundId") long refundId, @Param("error") String error);

    /**
     * [T-07] 실패로 닫은 뒤 PG에서 승인된 결제의 전액 환불 요청 (ORDER_VOID). 결제당 한 번만.
     * @return 남긴 건수 (이미 있거나 PG 거래 ID가 없으면 0)
     */
    int insertVoidRefund(@Param("paymentId") long paymentId);
}
