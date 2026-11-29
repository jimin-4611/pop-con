package com.popcon.recommend.mapper;

import com.popcon.recommend.domain.RecommendCandidate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** [R-01] 추천 후보·행동 신호, [R-06] 코스 추천 주변 행사 조회 */
@Mapper
public interface RecommendationMapper {

    /** 행동 신호: source = WISH / BOOK / VIEW, tasteType = CATEGORY / GENRE, cnt = 행사 수 */
    record TasteSignal(String source, String tasteType, String tasteKey, long cnt) {}

    record CourseBase(long eventId, String title, String venueName, BigDecimal lat, BigDecimal lng) {}

    /**
     * 추천 후보: 화면에 보이는 행사 중 [today, until]과 기간이 겹치는 것.
     * 이미 찜했거나 예매(진행 중·확정)한 행사, 회원 자신이 등록한 행사는 뺀다. 인기순 limit개
     */
    List<RecommendCandidate> findCandidates(@Param("memberId") long memberId, @Param("today") LocalDate today,
                                            @Param("until") LocalDate until, @Param("limit") int limit);

    /** 찜·확정 예매·관람 기록의 카테고리·장르별 행사 수 */
    List<TasteSignal> findSignals(@Param("memberId") long memberId);

    /** 코스 기준 행사 (보이는 행사 + 종료 행사). 없으면 null */
    CourseBase findCourseBase(@Param("eventId") long eventId);

    /**
     * 기준 좌표에서 radius(m) 안의 보이는 행사 중 [today, until]과 기간이 겹치는 것. 가까운 순 limit개.
     * 위도·경도 상자로 먼저 거른 뒤(idx_venue_lat_lng) 구면 거리로 다시 거른다
     */
    List<RecommendCandidate> findNearby(@Param("eventId") long eventId, @Param("lat") double lat,
                                        @Param("lng") double lng, @Param("latDelta") double latDelta,
                                        @Param("lngDelta") double lngDelta, @Param("radius") int radius,
                                        @Param("today") LocalDate today, @Param("until") LocalDate until,
                                        @Param("limit") int limit);
}
