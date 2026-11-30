package com.popcon.ticketing.seatmap.dto;

/** [T-02] AI 사진 분석을 쓸 수 있는지 (API 키가 없으면 false) */
public record SeatMapAiStatus(boolean enabled) {
}
