package com.popcon.ticketing.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * [T-07] 메인 앱 → 결제 서버 결제 요청용 트랜잭셔널 아웃박스.
 * 기존 payment_outbox 테이블을 event_type='PAYMENT_REQUEST'로 공유해 DDL 변경 없이 무유실 발행을 보장한다.
 */
@Mapper
public interface PaymentRequestOutboxMapper {
    String EVENT_TYPE = "PAYMENT_REQUEST";

    /** attemptCount: 지금까지 발행에 실패한 횟수 */
    record RequestOutboxRow(long outboxId, long orderId, String payload, int attemptCount) {}

    /** rejectReason: 결제 서버가 이 요청을 거절한 사유 (payload의 rejectReason). 거절되지 않았으면 null */
    record RequestState(String status, String rejectReason) {
        public boolean rejected() {
            return rejectReason != null;
        }
    }

    /** 주문의 첫 결제 요청. 이미 행이 있으면 0행 (다시 요청은 resetRejectedRequest) */
    int insertRequest(@Param("orderId") long orderId, @Param("payload") String payload);

    /** 거절된 요청을 새 본문으로 바꿔 다시 발행 대기로 돌린다. 발행 전·처리 중이거나 결제 기록이 생긴 요청은 0행 */
    int resetRejectedRequest(@Param("orderId") long orderId, @Param("payload") String payload);

    /** 결제 서버의 거절(REJECTED 결과)을 요청 행에 남긴다. requestId가 다르면(이미 다시 요청함) 0행 */
    int markRejected(@Param("orderId") long orderId, @Param("requestId") String requestId,
                     @Param("reason") String reason);

    RequestState findRequest(@Param("orderId") long orderId);

    /** 발행 대기 요청 (오래된 것부터). maxAttempts번 실패한 요청은 더 보내지 않으므로 뺀다 */
    List<RequestOutboxRow> lockPendingRequests(@Param("limit") int limit, @Param("maxAttempts") int maxAttempts);

    int markPublished(@Param("ids") List<Long> ids);

    int markFailed(@Param("ids") List<Long> ids, @Param("error") String error);
}
