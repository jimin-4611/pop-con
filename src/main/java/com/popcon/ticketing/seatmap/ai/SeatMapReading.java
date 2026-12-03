package com.popcon.ticketing.seatmap.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/**
 * [T-02] Claude가 좌석 배치도 사진을 읽은 날것의 결과 (구조화 출력 스키마).
 * 값의 범위·종류는 믿지 않는다. SeatMapNormalizer가 화면에 넘길 값으로 바꾼다.
 */
public record SeatMapReading(
        @JsonPropertyDescription("좌석 배치도 사진이면 true. 배치도가 아니거나 좌석 구역을 하나도 읽을 수 없으면 false.")
        boolean seatMap,

        @JsonPropertyDescription("무엇을 읽었고 무엇이 불확실한지 사용자에게 알려 줄 한국어 한두 문장 (100자 이내).")
        String note,

        @JsonPropertyDescription("메인 무대 또는 스크린의 위치. 사진에 없으면 found=false.")
        Stage stage,

        @JsonPropertyDescription("범례나 색 구분에 나온 좌석 등급 목록. 범례가 없으면 구역에 쓴 등급 이름만.")
        List<Grade> grades,

        @JsonPropertyDescription("좌석 구역 목록. 통로로 나뉜 좌석 덩어리 하나가 구역 하나다. 최대 60개.")
        List<Section> sections,

        @JsonPropertyDescription("입구·출구·콘솔·벽·보조 무대·통로 같은 시설물 목록.")
        List<Facility> facilities) {

    public record Stage(
            @JsonPropertyDescription("사진에 무대나 스크린이 있으면 true.")
            boolean found,
            @JsonPropertyDescription("왼쪽 끝 (사진 왼쪽 0, 오른쪽 1).")
            double left,
            @JsonPropertyDescription("위쪽 끝 (사진 위 0, 아래 1).")
            double top,
            @JsonPropertyDescription("오른쪽 끝 (0~1).")
            double right,
            @JsonPropertyDescription("아래쪽 끝 (0~1).")
            double bottom,
            @JsonPropertyDescription("무대 기울기(도). 가운데를 축으로 시계 방향이 양수. -180~180. 반듯하면 0.")
            int rotation,
            @JsonPropertyDescription("무대의 객석 쪽 변이 둥근 정도(도). 객석 쪽으로 볼록하게 나오면 양수(보통 20~90), 안으로 들어가면 음수. 곧으면 0.")
            int curve) {

        public Stage(boolean found, double left, double top, double right, double bottom) {
            this(found, left, top, right, bottom, 0, 0);
        }
    }

    public record Grade(
            @JsonPropertyDescription("등급 이름 (예: VIP석, R석, S석, A석, 휠체어석).")
            String name) {
    }

    public record Section(
            @JsonPropertyDescription("SEATS(줄 맞춰 놓인 지정석) 또는 STANDING(좌석 없는 스탠딩·플로어 구역).")
            String kind,

            @JsonPropertyDescription("층 이름 (예: 1층, 2층, 발코니). 사진에 1F, 2층, 1st floor 같은 층 표기가 있으면 \"1층\", \"2층\"으로 바꿔 적는다. 층 표기가 전혀 없을 때만 빈 문자열.")
            String floor,

            @JsonPropertyDescription("사진에 적힌 구역 이름 그대로 (예: A구역, 101, FLOOR). 층 이름은 빼고, 없으면 위치로 지은 짧은 이름.")
            String name,

            @JsonPropertyDescription("이 구역의 좌석 등급 이름. grades의 이름 중 하나. 알 수 없으면 '일반석'.")
            String gradeName,

            @JsonPropertyDescription("SEATS: 열 수 (1~60). rowSeats 개수와 같다. STANDING: 0.")
            int rows,

            @JsonPropertyDescription("SEATS: 열마다 하나씩 센 좌석 개수 (각 1~80). 무대에서 가장 가까운 열부터 순서대로. 5~13번이 있는 열은 9. STANDING: 빈 목록.")
            List<Integer> rowSeats,

            @JsonPropertyDescription("SEATS: 열마다 첫 좌석에 적힌 번호 (각 1~999). rowSeats와 같은 순서·같은 개수. 첫 좌석은 numbering이 LTR이면 관객 왼쪽 끝, RTL이면 관객 오른쪽 끝 좌석. 번호가 적혀 있지 않으면 1. STANDING: 빈 목록.")
            List<Integer> seatStarts,

            @JsonPropertyDescription("무대에서 가장 가까운 열에 적힌 열 이름 그대로. 숫자 열은 1~999 (예: \"1\", \"4\"), 알파벳 열은 대문자 1~2자 (예: \"A\", \"C\", \"AA\"). '열'은 붙이지 않는다. 적혀 있지 않으면 숫자 열 \"1\", 알파벳 열 \"A\".")
            String firstRowLabel,

            @JsonPropertyDescription("구역 상자에서 무대에 가장 가까운 열이 붙어 있는 변 (무대를 향한 쪽): TOP, BOTTOM, LEFT, RIGHT 중 하나.")
            String frontEdge,

            @JsonPropertyDescription("좌석 번호가 커지는 방향, 무대를 바라보는 관객 기준. 관객 왼쪽에서 오른쪽으로 커지면 LTR, 오른쪽에서 왼쪽으로 커지면 RTL.")
            String numbering,

            @JsonPropertyDescription("구역 상자의 왼쪽 끝 (사진 왼쪽 0, 오른쪽 1).")
            double left,
            @JsonPropertyDescription("구역 상자의 위쪽 끝 (사진 위 0, 아래 1).")
            double top,
            @JsonPropertyDescription("구역 상자의 오른쪽 끝 (0~1).")
            double right,
            @JsonPropertyDescription("구역 상자의 아래쪽 끝 (0~1).")
            double bottom,

            @JsonPropertyDescription("STANDING 구역의 정원(명). 사진에 적혀 있을 때만, 아니면 0. SEATS는 0.")
            int capacity,

            @JsonPropertyDescription("구역 기울기(도). 가운데를 축으로 시계 방향이 양수. -180~180. 반듯하면 0. 열이 사진에서 수평·수직으로 반듯하게 놓였으면 0. STANDING은 0.")
            int rotation,

            @JsonPropertyDescription("굴곡(도). 가장 긴 열이 무대를 감싸며 휘는 각도. -180~180, 음수는 반대로 휜다. 열이 곧으면 0. STANDING은 0.")
            int curve) {

        public Section(String kind, String floor, String name, String gradeName, int rows, List<Integer> rowSeats,
                       List<Integer> seatStarts, String firstRowLabel, String frontEdge, String numbering,
                       double left, double top, double right, double bottom, int capacity) {
            this(kind, floor, name, gradeName, rows, rowSeats, seatStarts, firstRowLabel, frontEdge, numbering,
                    left, top, right, bottom, capacity, 0, 0);
        }
    }

    public record Facility(
            @JsonPropertyDescription("ENTRANCE(입구·게이트), EXIT(출구), CONSOLE(음향·조명 콘솔), WALL(벽·기둥), STAGE(돌출·보조 무대), PATH(통로), STAIRS(계단) 중 하나.")
            String type,
            @JsonPropertyDescription("사진에 적힌 이름 (예: GATE 1, 출구 2). 없으면 빈 문자열.")
            String name,
            @JsonPropertyDescription("왼쪽 끝 (0~1).")
            double left,
            @JsonPropertyDescription("위쪽 끝 (0~1).")
            double top,
            @JsonPropertyDescription("오른쪽 끝 (0~1).")
            double right,
            @JsonPropertyDescription("아래쪽 끝 (0~1).")
            double bottom,
            @JsonPropertyDescription("시설 기울기(도). 가운데를 축으로 시계 방향이 양수. -180~180. 반듯하면 0.")
            int rotation,
            @JsonPropertyDescription("굴곡(도). 긴 변을 따라 띠처럼 휘는 각도. 가운데가 사진 아래쪽(세로로 긴 시설은 오른쪽)으로 볼록하면 양수, 반대면 음수. -180~180. 곧으면 0. STAGE는 객석 쪽 변만 둥글다.")
            int curve) {

        public Facility(String type, String name, double left, double top, double right, double bottom) {
            this(type, name, left, top, right, bottom, 0, 0);
        }
    }
}
