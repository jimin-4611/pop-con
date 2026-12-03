package com.popcon.systemstatus.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/** [A] 시스템 상태 화면용 조회. 읽기만 한다 */
@Mapper
public interface SystemStatusMapper {

    int ping();

    /** since 이후 결제 서버로 넘어간 결제 요청 수 */
    long countPaymentsRequestedSince(@Param("since") LocalDateTime since);

    /** since 이후 결과가 정해진(승인·실패) 결제 수 */
    long countPaymentsSettledSince(@Param("since") LocalDateTime since);

    /** RabbitMQ로 아직 못 보낸 결제 결과 수 */
    long countPendingOutbox();

    /** 아직 못 보낸 메일 수 */
    long countPendingMails();

    /** since 이후 보낸 메일 수 */
    long countMailsSentSince(@Param("since") LocalDateTime since);
}
