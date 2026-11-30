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

    /** 처리 대기 환불 (refund_id가 afterId보다 큰 것부터). 결제 서버를 여러 대 띄워도 같은 건을 동시에 집지 않게 SKIP LOCKED */
    List<RefundRow> lockRequested(@Param("afterId") long afterId, @Param("limit") int limit);

    int markDone(@Param("refundId") long refundId, @Param("pgCancelTid") String pgCancelTid);

    int markFailed(@Param("refundId") long refundId, @Param("error") String error);
}
