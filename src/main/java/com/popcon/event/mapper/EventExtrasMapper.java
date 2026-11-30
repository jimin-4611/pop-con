package com.popcon.event.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * [P][C-05][C-10] 관계자가 등록·수정하는 행사 부가 정보: 행사 공지(event.notice), 태그(event_tag),
 * 회차 출연진(event_schedule.cast_info). 지정석(T)·입장권(P) 등록이 같이 쓴다.
 */
@Mapper
public interface EventExtrasMapper {

    int updateNotice(@Param("eventId") long eventId, @Param("notice") String notice);

    int deleteTags(@Param("eventId") long eventId);

    int insertTags(@Param("eventId") long eventId, @Param("tags") List<String> tags);

    /** 대표 행사(event_schedule.event_id)의 회차 번호로 출연진을 넣는다 */
    int updateScheduleCast(@Param("eventId") long eventId, @Param("roundNo") int roundNo,
                           @Param("cast") String cast);

    /** 회차 번호별 출연진. 컬럼 순서 = 생성자 순서 */
    record ScheduleCast(int roundNo, String cast) {}

    /** 출연진이 있는 회차만 */
    List<ScheduleCast> findScheduleCasts(@Param("eventId") long eventId);

    String findNotice(@Param("eventId") long eventId);

    List<String> findTags(@Param("eventId") long eventId);
}
