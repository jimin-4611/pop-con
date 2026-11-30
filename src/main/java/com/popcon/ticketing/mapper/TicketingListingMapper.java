package com.popcon.ticketing.mapper;

import com.popcon.ticketing.dto.TicketingLayout;
import com.popcon.ticketing.dto.TicketingListingRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface TicketingListingMapper {
    /** useWaitingRoom: true = 티켓팅 페이지(대기실), false = 일반예매 페이지(대기실 없는 좌석 행사) */
    List<TicketingListingRow> findOpenOrUpcoming(@Param("now") LocalDateTime now,
                                                 @Param("useWaitingRoom") boolean useWaitingRoom);

    /** [P] 일반예매 페이지의 인원 예약(입장권) 행사 한 줄. 컬럼 순서 = 생성자 순서 */
    record EntryListingRow(long eventId, String title, String category, String venue, String address,
                           String imageUrl, Integer minPrice, Integer maxPrice, LocalDateTime opensAt,
                           LocalDateTime closesAt, int maxPerMember, java.time.LocalDate startDate,
                           java.time.LocalDate endDate) {}

    List<EntryListingRow> findEntryOpenOrUpcoming(@Param("now") LocalDateTime now);

    TicketingListingRow findPublishedById(@Param("id") long id);

    /** [P][T] 대표 행사의 회차 (회차 번호 순). 회차 없는 예전 공연은 빈 목록 */
    List<TicketingListingRow.RoundRow> findRounds(@Param("headEventId") long headEventId);

    TicketingLayout.Size findLayoutSize(@Param("layoutId") long layoutId);

    /** [T-18][P] 이 티켓팅이 대기실을 쓰는지 (false면 일반예매). 없으면 null */
    Boolean findUseWaitingRoom(@Param("ticketingId") long ticketingId);

    List<TicketingLayout.Seat> findSeats(@Param("layoutId") long layoutId);

    List<TicketingLayout.Facility> findFacilities(@Param("layoutId") long layoutId);
}
