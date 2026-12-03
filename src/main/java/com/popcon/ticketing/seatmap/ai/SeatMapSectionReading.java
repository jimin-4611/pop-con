package com.popcon.ticketing.seatmap.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/** [T-02] Claude가 좌석 구역 하나를 확대한 사진에서 센 날것의 결과 (구조화 출력 스키마). 값의 범위는 믿지 않는다 */
public record SeatMapSectionReading(
        @JsonPropertyDescription("사진 위쪽(무대 쪽) 열부터 아래로, 열마다 하나씩 센 좌석 개수. 가운데 구역의 좌석만 센다.")
        List<Integer> rowSeats,

        @JsonPropertyDescription("좌석을 또렷하게 하나씩 셀 수 있었으면 true. 흐리거나 겹쳐서 어림했으면 false.")
        boolean counted) {
}
