package com.popcon.ticketing.seatmap.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/**
 * [T-02] 대화로 배치도를 만들 때 Claude가 돌려주는 날것의 결과 (구조화 출력 스키마).
 * 값의 범위·종류는 믿지 않는다. SeatMapChatService가 화면에 넘길 값으로 바꾼다.
 */
public record SeatMapChatReading(
        @JsonPropertyDescription("사용자에게 보여 줄 한국어 답. 무엇을 만들었거나 바꿨는지, 스스로 정한 값이 있으면 무엇인지 두세 문장으로. 300자 이내.")
        String reply,

        @JsonPropertyDescription("이번 답에서 배치도를 만들었거나 바꿨으면 true. 질문에 답하거나 되물을 뿐이면 false.")
        boolean changed,

        @JsonPropertyDescription("changed가 true면 바뀐 뒤의 배치도 전체(바꾸지 않은 구역·시설도 그대로 포함). changed가 false면 seatMap false에 목록은 모두 빈 값.")
        SeatMapReading layout,

        @JsonPropertyDescription("사용자가 가격을 말한 등급만. 가격을 말하지 않았으면 빈 목록.")
        List<GradePrice> prices,

        @JsonPropertyDescription("사용자가 열 단차(경사·계단식)를 말한 구역만. 말하지 않았으면 빈 목록.")
        List<RowRise> rises,

        @JsonPropertyDescription("사용자가 기울이기·회전·휘기(곡선)를 말한 구역만. 말하지 않았으면 빈 목록.")
        List<Tilt> tilts) {

    public record Tilt(
            @JsonPropertyDescription("구역의 층. 배치도의 floor와 똑같이 (없으면 빈 문자열).")
            String floor,
            @JsonPropertyDescription("구역 이름. 배치도의 name과 똑같이.")
            String name,
            @JsonPropertyDescription("기울기(도). 구역 가운데를 축으로 시계 방향이 양수. -180~180. 반듯하면 0.")
            int rotation,
            @JsonPropertyDescription("굴곡(도). 가장 긴 열이 무대를 감싸며 휘는 각도. -180~180, 음수는 반대로 휜다. 곧으면 0.")
            int curve) {
    }

    public record RowRise(
            @JsonPropertyDescription("구역의 층. 배치도의 floor와 똑같이 (없으면 빈 문자열).")
            String floor,
            @JsonPropertyDescription("구역 이름. 배치도의 name과 똑같이.")
            String name,
            @JsonPropertyDescription("뒤로 한 열 갈 때마다 올라가는 높이. 좌석 한 칸 폭이 1. 0~2. 평평하면 0.")
            double rowRise) {
    }

    public record GradePrice(
            @JsonPropertyDescription("등급 이름. 배치도에 있는 등급 이름과 똑같이.")
            String gradeName,
            @JsonPropertyDescription("가격(원). 15만원이면 150000.")
            int price) {
    }
}
