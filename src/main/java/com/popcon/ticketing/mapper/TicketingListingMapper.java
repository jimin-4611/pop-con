package com.popcon.ticketing.mapper;

import com.popcon.ticketing.dto.TicketingLayout;
import com.popcon.ticketing.dto.TicketingListingRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface TicketingListingMapper {
    List<TicketingListingRow> findOpenOrUpcoming(@Param("now") LocalDateTime now);

    TicketingListingRow findPublishedById(@Param("id") long id);

    /** [P][T] 대표 행사의 회차 (회차 번호 순). 회차 없는 예전 공연은 빈 목록 */
    List<TicketingListingRow.RoundRow> findRounds(@Param("headEventId") long headEventId);

    TicketingLayout.Size findLayoutSize(@Param("layoutId") long layoutId);

    List<TicketingLayout.Seat> findSeats(@Param("layoutId") long layoutId);

    List<TicketingLayout.Facility> findFacilities(@Param("layoutId") long layoutId);
}
