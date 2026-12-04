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

    record RequestOutboxRow(long outboxId, long orderId, String payload) {}

    int insertRequest(@Param("orderId") long orderId, @Param("payload") String payload);

    int existsRequest(@Param("orderId") long orderId);

    List<RequestOutboxRow> lockPendingRequests(@Param("limit") int limit);

    int markPublished(@Param("ids") List<Long> ids);

    int markFailed(@Param("ids") List<Long> ids, @Param("error") String error);
}
