package com.popcon.ticketing.service;

import org.springframework.http.HttpStatus;

import java.util.List;

/**
 * [T-06] 고른 좌석을 다른 분이 먼저 잡았다 (409). 화면이 전체 좌석을 다시 받지 않도록
 * 잡힌 좌석과, 같은 가격대에서 가까운 대체 좌석을 함께 알려 준다.
 *
 * @param takenSeatIds     선점할 수 없던 좌석. 잠금 경합(NOWAIT)으로 실패하면 어느 좌석인지 알 수 없어 요청한 좌석 전부
 * @param suggestedSeatIds 대신 고를 수 있는 좌석 (같은 매수). 찾지 못하면 비어 있다
 */
public class SeatTakenException extends BookingException {
    private final List<Long> takenSeatIds;
    private final List<Long> suggestedSeatIds;

    public SeatTakenException(String message, List<Long> takenSeatIds) {
        this(message, takenSeatIds, List.of());
    }

    private SeatTakenException(String message, List<Long> takenSeatIds, List<Long> suggestedSeatIds) {
        super(HttpStatus.CONFLICT, message);
        this.takenSeatIds = List.copyOf(takenSeatIds);
        this.suggestedSeatIds = List.copyOf(suggestedSeatIds);
    }

    public SeatTakenException withSuggestions(List<Long> suggestions) {
        return new SeatTakenException(getMessage(), takenSeatIds, suggestions);
    }

    public List<Long> takenSeatIds() {
        return takenSeatIds;
    }

    public List<Long> suggestedSeatIds() {
        return suggestedSeatIds;
    }
}
