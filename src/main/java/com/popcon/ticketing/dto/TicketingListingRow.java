package com.popcon.ticketing.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 티켓팅 한 줄. 컬럼 순서 = 생성자 순서.
 * [P][T] eventId는 판매 단위인 그 회차의 행사, headEventId는 목록·상세에 보이는 대표(1회차) 행사다.
 * roundNo: 회차 없이 등록한 예전 공연은 null
 */
public record TicketingListingRow(long id, String title, String category, String venue, String address,
                                 String description, String imageUrl, Integer minPrice, Integer maxPrice,
                                 LocalDateTime opensAt, LocalDateTime closesAt, int maxPerMember,
                                 LocalDate startDate, LocalDate endDate, boolean ended, long layoutId,
                                 long eventId, long headEventId, Integer roundNo,
                                 LocalDateTime showStartsAt, LocalDateTime showEndsAt, int roundCount) {

    /** [P][T] 회차 하나의 판매 기간과 좌석 수. 컬럼 순서 = 생성자 순서 */
    public record RoundRow(long ticketingId, int roundNo, LocalDateTime startsAt, LocalDateTime endsAt,
                           LocalDateTime opensAt, LocalDateTime closesAt, int available, int holding) {}
}
