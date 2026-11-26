package com.popcon.event.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/**
 * 좌석 배치도 사진을 Claude가 읽어 낸 결과 (구조화 출력 스키마).
 * 위치는 사진 크기에 대한 비율(0~1)로 받는다. 모델 값은 PartnerSeatMapService가 범위를 다시 맞춘다.
 */
public record SeatMapAnalysis(
        @JsonPropertyDescription("좌석 구역 목록. 사진에서 구분되는 좌석 덩어리 하나가 구역 하나다. 최대 30개.")
        List<Section> sections,

        @JsonPropertyDescription("무대 위치. 사진에 무대·스크린이 없으면 found=false.")
        Stage stage,

        @JsonPropertyDescription("무엇을 읽었고 무엇이 불확실한지 사용자에게 알려 줄 한국어 한두 문장 (80자 이내).")
        String note) {

    public record Section(
            @JsonPropertyDescription("구역 종류. SEATS(줄 맞춰 놓인 지정석), STANDING(좌석 없는 스탠딩·플로어 구역), TABLE(테이블 둘레에 앉는 테이블석) 중 하나.")
            String kind,

            @JsonPropertyDescription("구역 이름. 사진에 적힌 이름(예: 1층 A구역, 101구역)을 그대로, 없으면 위치로 지은 이름.")
            String name,

            @JsonPropertyDescription("좌석 등급 이름 (예: VIP석, R석, S석). 범례·색으로 판단하고, 알 수 없으면 '일반석'.")
            String gradeName,

            @JsonPropertyDescription("SEATS: 열 수. TABLE: 테이블 줄 수. STANDING: 0.")
            int rows,

            @JsonPropertyDescription("SEATS: 기준 열(무대에서 가장 가까운 1열)의 좌석 수. TABLE: 한 줄의 테이블 수. STANDING: 0.")
            int seatsPerRow,

            @JsonPropertyDescription("열마다 좌석 수가 다르면 1열부터 순서대로 적은 좌석 수 목록. 모든 열이 같거나 셀 수 없으면 빈 목록.")
            List<Integer> rowSeats,

            @JsonPropertyDescription("구역 중심의 가로 위치. 사진 왼쪽 끝 0, 오른쪽 끝 1.")
            double centerX,

            @JsonPropertyDescription("구역 중심의 세로 위치. 사진 위쪽 끝 0, 아래쪽 끝 1.")
            double centerY,

            @JsonPropertyDescription("구역이 사진에서 차지하는 가로 폭. 사진 전체 폭이 1.")
            double width,

            @JsonPropertyDescription("구역이 사진에서 차지하는 세로 높이. 사진 전체 높이가 1.")
            double height,

            @JsonPropertyDescription("STANDING 구역의 정원(명). 사진에 적혀 있으면 그 값, 없으면 0.")
            int capacity,

            @JsonPropertyDescription("TABLE 구역의 테이블당 좌석 수. 다른 종류는 0.")
            int tableSeats,

            @JsonPropertyDescription("구역을 시계 방향으로 돌린 각도(도). 0이면 1열이 사진 위쪽을 향하고, 1열이 아래쪽을 향하면 180.")
            int rotation,

            @JsonPropertyDescription("한 열이 휘는 각도(도, -180~180). 직선이면 0. 열의 양끝이 1열 쪽(무대 쪽)으로 말려 무대를 감싸면 양수, 반대로 휘면 음수.")
            int curve,

            @JsonPropertyDescription("부채꼴이면 true: 휜 구역에서 무대에서 멀어질수록 열이 눈에 띄게 길어진다.")
            boolean fan) {
    }

    public record Stage(
            @JsonPropertyDescription("사진에 무대나 스크린이 있으면 true.")
            boolean found,
            @JsonPropertyDescription("무대 왼쪽 끝 (0~1).")
            double left,
            @JsonPropertyDescription("무대 위쪽 끝 (0~1).")
            double top,
            @JsonPropertyDescription("무대 오른쪽 끝 (0~1).")
            double right,
            @JsonPropertyDescription("무대 아래쪽 끝 (0~1).")
            double bottom) {
    }
}
