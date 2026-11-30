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

    int approve(@Param("eventId") long eventId, @Param("approvedAt") LocalDateTime approvedAt);

    int reject(@Param("eventId") long eventId, @Param("reason") String reason);

    int approveRounds(@Param("eventId") long eventId, @Param("approvedAt") LocalDateTime approvedAt);

    int rejectRounds(@Param("eventId") long eventId, @Param("reason") String reason);
}
