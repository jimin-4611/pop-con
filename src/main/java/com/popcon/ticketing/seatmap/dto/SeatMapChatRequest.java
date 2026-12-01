package com.popcon.ticketing.seatmap.dto;

import com.popcon.ticketing.seatmap.ai.SeatMapReading;

import java.util.List;

/**
 * [T-02] 대화로 배치도 만들기 요청. 화면이 보낸 값이라 범위·모양을 믿지 않는다 (SeatMapChatService가 맞춘다).
 *
 * @param messages 대화 전체 (오래된 것부터). 마지막은 이번 사용자 요청
 * @param current  편집기의 지금 배치도. 사진 분석 결과와 같은 모양(위치는 캔버스 비율 0~1)
 * @param seatUnit 지금 배치도에서 좌석 한 칸의 크기 (캔버스 비율)
 * @param rises    지금 열 단차가 있는 구역
 * @param problems 편집기가 지금 배치도에서 찾은 문제 (겹침, 막힌 구역 등). 사용자에게 보이는 문장 그대로
 * @param tilts    지금 기울이거나 휜 구역
 */
public record SeatMapChatRequest(List<Turn> messages, SeatMapReading current, double seatUnit,
                                 List<RowRise> rises, List<String> problems, List<Tilt> tilts) {

    /** 구역의 기울기·굴곡 (도) */
    public record Tilt(String floor, String name, int rotation, int curve) {
    }

    /** 구역의 열 단차 (뒤로 한 열 갈 때마다 올라가는 높이, 좌석 한 칸 폭 = 1) */
    public record RowRise(String floor, String name, double rowRise) {
    }

    /** @param role "user" 또는 "assistant" */
    public record Turn(String role, String text) {
    }
}
