package com.popcon.ticketing.seatmap.dto;

import java.util.List;

/**
 * [T-02] 구역 하나를 확대해 다시 센 결과.
 *
 * @param rowSeats 무대에서 가까운 열부터 열마다 좌석 수 (각 1~80, 최대 60열). 세지 못했으면 빈 목록
 * @param counted  하나씩 셀 수 있었으면 true, 어림했으면 false
 */
public record SeatMapSectionCountResponse(List<Integer> rowSeats, boolean counted) {
}
