package com.popcon.event.dto;

import java.time.LocalDateTime;

/**
 * [C-04] 캘린더 "이 날짜 일정 바로 예매": 그날 예매할 수 있는 지정석 티켓팅 한 줄. 컬럼 순서 = 생성자 순서.
 * scheduleId·startsAt·roundNo: 그날 회차가 등록돼 있으면 그 회차, 회차 없이 기간만 있는 티켓팅이면 null.
 * [P][T] eventId·title은 대표(1회차) 행사, ticketingId는 그 회차의 티켓팅
 */
public record BookableTicketingRow(Long eventId, String title, Long ticketingId, Long scheduleId,
                                   LocalDateTime startsAt, Integer roundNo) {
}
