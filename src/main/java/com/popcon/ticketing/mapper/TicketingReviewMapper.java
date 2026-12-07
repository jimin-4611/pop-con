package com.popcon.ticketing.mapper;

import com.popcon.ticketing.dto.TicketingReviewRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface TicketingReviewMapper {
    List<TicketingReviewRow> findPage(@Param("status") String status, @Param("offset") int offset,
                                     @Param("size") int size);

    long count(@Param("status") String status);

    /**
     * [P] 심사 대기 중인 대표 티켓팅의 배치도 version을 잠그고 읽는다 (관계자 수정과 같은 잠금 순서: 배치도 → 행사).
     * 심사 대기가 아니면 null
     */
    Integer lockPendingLayoutVersion(@Param("eventId") long eventId);

    int approve(@Param("eventId") long eventId, @Param("approvedAt") LocalDateTime approvedAt);

    int reject(@Param("eventId") long eventId, @Param("reason") String reason);

    int approveRounds(@Param("eventId") long eventId, @Param("approvedAt") LocalDateTime approvedAt);

    int rejectRounds(@Param("eventId") long eventId, @Param("reason") String reason);
}
