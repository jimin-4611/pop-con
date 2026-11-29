package com.popcon.event.mapper;

import com.popcon.event.dto.BookableTicketingRow;
import com.popcon.event.dto.EventScheduleRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** [P][C-05] 행사 회차 (event_schedule) 조회. 회차 단위로 한 번에 읽는다 */
@Mapper
public interface EventScheduleMapper {

    /** 행사의 회차 전부 (취소된 회차 포함, 시작 시각 순) */
    List<EventScheduleRow> findByEventId(@Param("eventId") long eventId);

    /** 이 행사에 연결된, 판매 중이거나 오픈 예정인 지정석 티켓팅. 없으면 null */
    Long findOpenTicketingId(@Param("eventId") long eventId, @Param("now") LocalDateTime now);

    /** [C-04] date 하루에 예매할 수 있는 지정석 티켓팅 */
    List<BookableTicketingRow> findBookableOn(@Param("date") LocalDate date,
                                              @Param("dayStart") LocalDateTime dayStart,
                                              @Param("dayEnd") LocalDateTime dayEnd,
                                              @Param("now") LocalDateTime now);
}
