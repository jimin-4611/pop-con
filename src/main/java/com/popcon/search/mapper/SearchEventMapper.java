package com.popcon.search.mapper;

import com.popcon.event.dto.EventCard;
import com.popcon.search.dto.EventIndexRow;
import com.popcon.search.dto.EventTagRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** [S] 검색 색인용 행사 조회와, 검색 결과(행사 ID 목록)를 목록 카드로 바꾸는 조회 */
@Mapper
public interface SearchEventMapper {

    /** 전체 색인: 화면에 보이는 행사 전부. afterId 다음부터 limit건 (ID 오름차순) */
    List<EventIndexRow> findVisibleIndexRows(@Param("afterId") long afterId, @Param("limit") int limit);

    /**
     * 변경분 색인: (updated_at, event_id)가 (since, afterId)보다 뒤인 행사 (보이지 않게 된 행사도 포함해 visible로 구분).
     * afterId = 0이면 updated_at >= since
     */
    List<EventIndexRow> findChangedIndexRows(@Param("since") LocalDateTime since, @Param("afterId") long afterId,
                                             @Param("limit") int limit);

    /** 한 건 색인 */
    EventIndexRow findIndexRow(@Param("eventId") long eventId);

    List<EventTagRow> findTags(@Param("eventIds") List<Long> eventIds);

    /** 검색 결과 ID → 목록 카드. 지금 보이고 끝나지 않은 행사만 (DB가 기준). 순서는 서비스에서 맞춘다 */
    List<EventCard> findCardsByIds(@Param("eventIds") List<Long> eventIds, @Param("today") LocalDate today);
}
