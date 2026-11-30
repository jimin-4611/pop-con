package com.popcon.ticketbook.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** [H-01] 티켓북, [H-02] 관람 기록, [H-04] 연말 결산 요청·응답 */
public final class TicketbookDtos {

    private TicketbookDtos() {
    }

    /** VIEWED: 입장했거나 공연이 끝난 행사 / UPCOMING: 아직 안 본 행사 */
    public enum EntryStatus { VIEWED, UPCOMING }

    /**
     * 티켓북 한 칸 (행사 1건).
     *
     * @param category       PERFORMANCE / MOVIE / EXHIBITION / POPUP / COLLAB_CAFE / FESTIVAL
     * @param checkedIn      한 장이라도 입장 처리(USED)됐으면 true
     * @param viewedAt       입장 시각, 없으면 공연 시작 시각
     * @param recordEditable 메모·별점을 남길 수 있으면 true (공연이 시작됐거나 입장한 뒤)
     * @param roundNo        [P][T] 회차로 나눠 파는 행사의 회차 번호. 단일 공연은 null
     */
    public record Entry(long eventId, String title, String category, String genreName, String posterUrl,
                        String venueName, String regionName, LocalDateTime showStartsAt, int ticketCount,
                        String seatNames, long totalPrice, EntryStatus status, boolean checkedIn,
                        LocalDateTime viewedAt, Integer rating, String memo, boolean recordEditable,
                        Integer roundNo) {
    }

    /** 한 해의 티켓북. years는 티켓이 있는 연도 (선택 목록용) */
    public record TicketbookPage(int year, List<Integer> years, int viewedCount, int upcomingCount,
                                 List<Entry> entries) {
    }

    /** 메모·별점 저장. rating은 1~5 또는 null(지움), memo는 1000자 이내 또는 null(지움) */
    public record RecordRequest(Integer rating, String memo) {
    }

    /** 결산 구성비 한 줄 */
    public record Share(String name, int count, int percent) {
    }

    /** 자주 간 곳 한 줄 */
    public record Place(String name, int count) {
    }

    public record Highlight(long eventId, String title, LocalDate date) {
    }

    /**
     * 연말 결산 (yearly_recap.stats에 JSON으로 캐시한다).
     *
     * @param viewCount     본 행사 수 (VIEWED)
     * @param ticketCount   본 행사의 티켓 수
     * @param totalSpent    본 행사의 티켓 값 합계 (원)
     * @param categories    카테고리 구성비 (많은 순, 백분율 합 100)
     * @param monthly       1~12월 관람 수 (index 0 = 1월)
     * @param busiestMonth  가장 많이 본 달 (1~12). 없으면 null
     * @param averageRating 별점 평균 (소수 첫째 자리). 별점이 없으면 null
     * @param persona       가장 많이 본 카테고리로 정한 한 줄 별명
     */
    public record RecapStats(int year, int viewCount, int ticketCount, long totalSpent, List<Share> categories,
                             List<Place> topVenues, List<Place> topRegions, List<Integer> monthly,
                             Integer busiestMonth, Highlight firstView, Highlight lastView, int ratedCount,
                             Double averageRating, String topCategory, String persona,
                             LocalDateTime generatedAt) {
    }
}
