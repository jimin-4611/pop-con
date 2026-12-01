package com.popcon.ticketing.dto;

import java.util.List;

/**
 * 공개 상세 화면에 필요한 배치 형상과 표시 가격.
 *
 * @param editorDraft [T-02] 편집기 상태(JSON). 기울이거나 휜 구역을 화면에서 제자리에 그리는 데 쓴다. 예전 배치도는 null
 */
public record TicketingLayout(int columns, int rows, List<Seat> seats, List<Facility> facilities, String editorDraft) {
    public record Size(int columns, int rows, String editorDraft) {}

    public record Seat(long id, String name, int x, int y, int price) {}

    public record Facility(long id, String type, String name, int x, int y, int width, int height) {}
}
