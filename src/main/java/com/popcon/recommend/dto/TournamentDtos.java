package com.popcon.recommend.dto;

import com.popcon.event.dto.EventSummaryResponse;

import java.util.List;

/** [R-08] 취향 월드컵, [R-09] 결과 */
public final class TournamentDtos {

    private TournamentDtos() {
    }

    public record StartRequest(Integer size) {}

    public record PickRequest(int roundSize, int matchNo, long pickedEventId) {}

    /** 취향 점수 상위 항목 (결과 화면) */
    public record TasteScore(String code, String label, double score) {}

    /**
     * 한 판의 지금 상태. 진행 중이면 left/right가 이번 경기 후보, 끝났으면 winner와 topCategories가 있다.
     * 후보 행사가 숨김 처리되면 그 자리는 null일 수 있다 (화면은 "볼 수 없는 행사"로 표시).
     */
    public record TournamentView(long tournamentId, String status, int startSize, int roundSize, int matchNo,
                                 int totalMatches, String roundLabel, int pickedCount, int totalPicks,
                                 Long leftEventId, Long rightEventId,
                                 EventSummaryResponse left, EventSummaryResponse right,
                                 EventSummaryResponse winner, List<TasteScore> topCategories) {}
}
