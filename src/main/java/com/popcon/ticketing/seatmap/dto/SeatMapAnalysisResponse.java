package com.popcon.ticketing.seatmap.dto;

import java.util.List;

/**
 * [T-02] AI 좌석 배치도 분석 응답. 위치는 사진 크기에 대한 비율(0~1), 상자는 left &lt; right, top &lt; bottom.
 * 모든 값은 SeatMapNormalizer가 범위를 맞춘 뒤의 값이다.
 */
public record SeatMapAnalysisResponse(
        boolean seatMap,
        String note,
        Stage stage,
        List<Grade> grades,
        List<Section> sections,
        List<Facility> facilities) {

    public enum SectionKind { SEATS, STANDING }

    public enum FrontEdge { TOP, BOTTOM, LEFT, RIGHT }

    /** 좌석 번호가 커지는 방향, 무대를 바라보는 관객 기준 */
    public enum Numbering { LTR, RTL }

    public enum FacilityType { ENTRANCE, EXIT, CONSOLE, WALL, STAGE, PATH, STAIRS }

    /**
     * @param rotation 기울기(도, 시계 방향). 0이면 반듯하다
     * @param curve    객석 쪽 변이 둥근 정도(도). 0이면 곧다
     */
    public record Stage(boolean found, double left, double top, double right, double bottom, int rotation, int curve) {
        public static final Stage NONE = new Stage(false, 0, 0, 0, 0);

        public Stage(boolean found, double left, double top, double right, double bottom) {
            this(found, left, top, right, bottom, 0, 0);
        }
    }

    public record Grade(String name) {
    }

    /**
     * @param rows          SEATS: 1~60, STANDING: 0
     * @param rowSeats      길이 == rows, 각 1~80, 무대에서 가장 가까운 열부터
     * @param seatStarts    길이 == rows, 각 1~999. 열마다 첫 좌석(numbering 방향의 시작 끝) 번호
     * @param firstRowLabel 무대에서 가장 가까운 열의 이름. 숫자 1~999(앞자리 0 없음) 또는 대문자 1~2자
     * @param frontEdge     상자에서 무대에 가장 가까운 열이 붙어 있는 변
     * @param numbering     좌석 번호 방향 (관객 기준)
     * @param capacity      STANDING 정원 (모르면 0). SEATS는 0
     * @param rotation      기울기(도, 시계 방향). 0이면 반듯하다
     * @param curve         굴곡(도). 가장 긴 열이 무대를 감싸며 휘는 각도. 0이면 곧다
     */
    public record Section(
            SectionKind kind,
            String floor,
            String name,
            String gradeName,
            int rows,
            List<Integer> rowSeats,
            List<Integer> seatStarts,
            String firstRowLabel,
            FrontEdge frontEdge,
            Numbering numbering,
            double left, double top, double right, double bottom,
            int capacity,
            int rotation,
            int curve) {

        public Section(SectionKind kind, String floor, String name, String gradeName, int rows, List<Integer> rowSeats,
                       List<Integer> seatStarts, String firstRowLabel, FrontEdge frontEdge, Numbering numbering,
                       double left, double top, double right, double bottom, int capacity) {
            this(kind, floor, name, gradeName, rows, rowSeats, seatStarts, firstRowLabel, frontEdge, numbering,
                    left, top, right, bottom, capacity, 0, 0);
        }

        public int seatCount() {
            return rowSeats.stream().mapToInt(Integer::intValue).sum();
        }
    }

    /** @param rotation 기울기(도, 시계 방향) @param curve 굴곡(도). 둘 다 0이면 반듯한 네모다 */
    public record Facility(FacilityType type, String name, double left, double top, double right, double bottom,
                           int rotation, int curve) {

        public Facility(FacilityType type, String name, double left, double top, double right, double bottom) {
            this(type, name, left, top, right, bottom, 0, 0);
        }
    }
}
