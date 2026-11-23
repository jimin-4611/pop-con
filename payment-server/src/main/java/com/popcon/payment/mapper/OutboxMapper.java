package com.popcon.payment.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** [T-07] 트랜잭셔널 아웃박스. 결제 결과와 같은 트랜잭션에 발행 대기 기록을 남긴다 */
@Mapper
public interface OutboxMapper {

    record OutboxRow(long outboxId, long orderId, String payload) {}

    int insertOutbox(@Param("orderId") long orderId, @Param("eventType") String eventType,
                     @Param("payload") String payload);

    /** 오래된 발행 대기 건부터. 결제 서버를 여러 대 띄워도 같은 행을 두 번 집지 않게 SKIP LOCKED */
    List<OutboxRow> lockPending(@Param("limit") int limit);

    int markPublished(@Param("ids") List<Long> ids);

    int markFailed(@Param("ids") List<Long> ids, @Param("error") String error);
}
