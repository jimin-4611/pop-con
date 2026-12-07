package com.popcon.ticketing.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface TicketingWaitingRoomMapper {
    record Room(long ticketingId, LocalDateTime opensAt, LocalDateTime closesAt, Long ownerMemberId) {}

    Room findRoom(@Param("ticketingId") long ticketingId);

    /** [T-18] 공개된 지정석 회차인지 (대기실을 쓰지 않는 일반예매 포함). 대기실이 없는 회차의 CLOSED와 없는 회차의 404를 나눈다 */
    boolean existsPublishedTicketing(@Param("ticketingId") long ticketingId);

    List<Room> findOpenRooms(@Param("now") LocalDateTime now);
}
