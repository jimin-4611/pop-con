package com.popcon.event.dto;

import org.apache.ibatis.annotations.AutomapConstructor;

import java.time.LocalDateTime;

/**
 * [P][C-05] 회차 한 줄 (event_schedule + 그 회차 입장권 재고 합계). 컬럼 순서 = 생성자 순서.
 * capacity·remaining: 이 회차에 입장권 권종이 없으면 null (지정석·정보 행사)
 * saleClosesAt: [P][T] 이 회차 지정석 티켓팅의 판매 마감. 회차 티켓팅이 없으면 null
 * saleOpensAt: 이 회차 예매 오픈 시각 (EventScheduleMapper.findByEventId 참고). 알 수 없으면 null
 */
public record EventScheduleRow(Long scheduleId, Integer roundNo, LocalDateTime startsAt, LocalDateTime endsAt,
                               String status, Long ticketingId, Integer capacity, Integer remaining,
                               LocalDateTime saleClosesAt, String castInfo, LocalDateTime saleOpensAt) {

    @AutomapConstructor
    public EventScheduleRow {
    }

    public EventScheduleRow(Long scheduleId, Integer roundNo, LocalDateTime startsAt, LocalDateTime endsAt,
                            String status, Long ticketingId, Integer capacity, Integer remaining,
                            LocalDateTime saleClosesAt) {
        this(scheduleId, roundNo, startsAt, endsAt, status, ticketingId, capacity, remaining, saleClosesAt, null,
                null);
    }

    public EventScheduleRow(Long scheduleId, Integer roundNo, LocalDateTime startsAt, LocalDateTime endsAt,
                            String status, Long ticketingId, Integer capacity, Integer remaining) {
        this(scheduleId, roundNo, startsAt, endsAt, status, ticketingId, capacity, remaining, null, null, null);
    }
}
