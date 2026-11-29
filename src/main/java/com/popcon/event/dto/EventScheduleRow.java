package com.popcon.event.dto;

import java.time.LocalDateTime;

/**
 * [P][C-05] 회차 한 줄 (event_schedule + 그 회차 입장권 재고 합계). 컬럼 순서 = 생성자 순서.
 * capacity·remaining: 이 회차에 입장권 권종이 없으면 null (지정석·정보 행사)
 */
public record EventScheduleRow(Long scheduleId, Integer roundNo, LocalDateTime startsAt, LocalDateTime endsAt,
                               String status, Long ticketingId, Integer capacity, Integer remaining) {
}
