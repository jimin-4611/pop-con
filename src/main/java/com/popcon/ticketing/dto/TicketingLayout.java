package com.popcon.ticketing.dto;

import java.util.List;

/** 공개 상세 화면에 필요한 배치 형상과 표시 가격. */
public record TicketingLayout(int columns, int rows, List<Seat> seats, List<Facility> facilities) {
    public record Size(int columns, int rows) {}

    public record Seat(long id, String name, int x, int y, int price) {}

    public record Facility(long id, String type, String name, int x, int y, int width, int height) {}
}
