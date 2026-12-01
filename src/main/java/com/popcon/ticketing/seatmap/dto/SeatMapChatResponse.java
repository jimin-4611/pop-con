package com.popcon.ticketing.seatmap.dto;

import java.util.List;

/**
 * [T-02] 대화로 배치도 만들기 응답.
 *
 * @param reply  사용자에게 보여 줄 답
 * @param layout 바뀐 뒤의 배치도 전체. 이번 답에서 배치도가 바뀌지 않았으면 null
 * @param prices 사용자가 말한 등급 가격. 없으면 빈 목록
 * @param rises  사용자가 말한 구역의 열 단차 (0~2). 없으면 빈 목록
 * @param tilts  사용자가 말한 구역의 기울기·굴곡 (-180~180도). 없으면 빈 목록
 */
public record SeatMapChatResponse(String reply, SeatMapAnalysisResponse layout, List<GradePrice> prices,
                                  List<RowRise> rises, List<Tilt> tilts) {

    public record Tilt(String floor, String name, int rotation, int curve) {
    }

    public record RowRise(String floor, String name, double rowRise) {
    }

    public record GradePrice(String gradeName, int price) {
    }
}
