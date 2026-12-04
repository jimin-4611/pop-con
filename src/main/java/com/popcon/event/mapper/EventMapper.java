package com.popcon.event.mapper;

import com.popcon.event.domain.Category;
import com.popcon.event.domain.Event;
import com.popcon.event.domain.EventLink;
import com.popcon.event.domain.EventOperatingHour;
import com.popcon.event.domain.Venue;
import com.popcon.event.dto.EventCard;
import com.popcon.event.dto.EventSearchCondition;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/** 행사 조회 (event + venue/genre/region 조인, 운영 시간·예매처 링크·태그) */
@Mapper
public interface EventMapper {

    /** 공개 상세 조회. 공개 상태가 아니면 null */
    Event findById(Long eventId);

    List<EventCard> findAll(EventSearchCondition condition);

    long countAll(EventSearchCondition condition);

    /** 홈 캐러셀: 진행 중·예정 행사 중 조회수 높은 순 */
    List<EventCard> findPopular(@Param("today") LocalDate today, @Param("limit") int limit);

    /** 캘린더: [from, to] 기간과 겹치는 행사 */
    List<EventCard> findInPeriod(@Param("from") LocalDate from,
                                 @Param("to") LocalDate to,
                                 @Param("category") Category category);

    Venue findVenueById(Long venueId);

    String findGenreName(Integer genreId);

    List<EventOperatingHour> findOperatingHours(Long eventId);

    List<EventLink> findLinks(Long eventId);

    List<String> findTags(Long eventId);

    /** [C-05] 메모리에 모은 조회수를 한 번에 더한다 (view_count = view_count + delta. 읽어서 계산하지 않는다) */
    int addViewCount(@Param("eventId") Long eventId, @Param("delta") long delta);
}
