package com.popcon.ticketing.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface TicketingWaitingRoomMapper {
    record Room(long ticketingId, LocalDateTime opensAt, LocalDateTime closesAt, Long ownerMemberId) {}

    Room findRoom(@Param("ticketingId") long ticketingId);

    List<Room> findOpenRooms(@Param("now") LocalDateTime now);
}
