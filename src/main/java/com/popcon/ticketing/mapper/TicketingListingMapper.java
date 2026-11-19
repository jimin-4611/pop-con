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

    TicketingLayout.Size findLayoutSize(@Param("layoutId") long layoutId);

    List<TicketingLayout.Seat> findSeats(@Param("layoutId") long layoutId);

    List<TicketingLayout.Facility> findFacilities(@Param("layoutId") long layoutId);
}
