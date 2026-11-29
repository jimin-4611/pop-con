package com.popcon.recommend.dto;

import com.popcon.event.dto.EventSummaryResponse;

import java.time.LocalDate;
import java.util.List;

/** [R-01] 추천 목록, [R-06] 코스 추천 응답 */
public final class RecommendationDtos {

    private RecommendationDtos() {
    }

    /** slot: TASTE(취향) / POPULAR(취향 정보 없음, 인기) / DISCOVERY(발견 슬롯 R-05) */
    public record RecommendedEvent(EventSummaryResponse event, String slot, String reason) {}

    /**
     * personalized=false면 취향 정보가 없어 인기순으로 채웠다 (관심사 고르기를 권할 때 쓴다).
     * from~until은 추천 대상 기간 (오늘부터 14일)
     */
    public record RecommendationResponse(List<RecommendedEvent> items, boolean personalized, LocalDate from,
                                         LocalDate until) {}

    /** legMeters: 앞 장소(첫 곳은 기준 행사 장소)에서 온 직선 거리, walkMinutes: 그 거리의 도보 시간 */
    public record CourseStop(int order, EventSummaryResponse event, int legMeters, int walkMinutes) {}

    /** available=false면 기준 행사 장소에 좌표가 없어 코스를 만들 수 없다 */
    public record CourseResponse(long eventId, String baseTitle, String baseVenueName, boolean available,
                                 int radiusMeters, List<CourseStop> stops) {}
}
