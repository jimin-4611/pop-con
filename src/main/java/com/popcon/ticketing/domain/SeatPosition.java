package com.popcon.ticketing.domain;

/** [T-06] 배치도 위 좌석 위치 (layout_seat.grid_column = 칸, grid_row = 줄)와 가격 */
public record SeatPosition(long seatId, int gridColumn, int gridRow, int price) {}
