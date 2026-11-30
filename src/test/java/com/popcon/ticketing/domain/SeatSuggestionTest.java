package com.popcon.ticketing.domain;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** [T-06] 대체 좌석: 원래 자리 가까이의 붙은 같은 가격 좌석, 실패한 좌석은 빼고, 몰리지 않게 가까운 몇 묶음 중 하나 */
class SeatSuggestionTest {
    /** 첫 번째(가장 가까운) 묶음을 고르게 하는 난수 */
    private static final Random FIRST = new Random() {
        @Override
        public int nextInt(int bound) {
            return 0;
        }
    };

    private static SeatPosition seat(long id, int column, int row, int price) {
        return new SeatPosition(id, column, row, price);
    }

    /** row 줄에 columns 칸까지, id = row * 100 + column */
    private static List<SeatPosition> line(int row, int columns, int price) {
        List<SeatPosition> seats = new ArrayList<>();
        for (int c = 1; c <= columns; c++) seats.add(seat(row * 100L + c, c, row, price));
        return seats;
    }

    @Test
    void picksTheNearestAdjacentBlockInTheSameRowAndSkipsTheFailedSeats() {
        List<SeatPosition> seats = new ArrayList<>(line(1, 10, 100));
        seats.addAll(line(2, 10, 100));
        // 1줄 5·6번을 원했는데 실패
        List<Long> picked = SeatSuggestion.pick(seats, Set.of(105L, 106L), 2, 1, 5.5, FIRST);

        assertThat(picked).hasSize(2).doesNotContain(105L, 106L);
        assertThat(picked.get(1) - picked.get(0)).as("붙은 좌석").isEqualTo(1);
        assertThat(picked).allMatch(id -> id / 100 == 1).as("같은 줄 우선");
    }

    @Test
    void neverMixesPricesInsideAnAdjacentBlock() {
        List<SeatPosition> seats = List.of(seat(1, 1, 1, 100), seat(2, 2, 1, 200), seat(3, 1, 2, 100), seat(4, 2, 2, 100));

        assertThat(SeatSuggestion.pick(seats, Set.of(), 2, 1, 1.5, FIRST)).containsExactly(3L, 4L);
    }

    @Test
    void fallsBackToTheNearestSeatsWhenNoAdjacentBlockExists() {
        List<SeatPosition> seats = List.of(seat(1, 1, 1, 100), seat(2, 3, 1, 100), seat(3, 9, 5, 100));

        assertThat(SeatSuggestion.pick(seats, Set.of(), 2, 1, 2, FIRST)).containsExactly(1L, 2L);
    }

    @Test
    void returnsNothingWhenThereAreNotEnoughFreeSeats() {
        assertThat(SeatSuggestion.pick(List.of(seat(1, 1, 1, 100)), Set.of(), 2, 1, 1, FIRST)).isEmpty();
        assertThat(SeatSuggestion.pick(List.of(seat(1, 1, 1, 100), seat(2, 2, 1, 100)), Set.of(2L), 2, 1, 1, FIRST)).isEmpty();
    }

    @Test
    void spreadsLosersOverAFewNearbyBlocksInsteadOfOne() {
        List<SeatPosition> seats = line(1, 20, 100);
        Set<List<Long>> seen = new HashSet<>();
        Random random = new Random(42);
        for (int i = 0; i < 200; i++) seen.add(SeatSuggestion.pick(seats, Set.of(110L), 1, 1, 10, random));

        assertThat(seen).hasSizeBetween(2, SeatSuggestion.SPREAD);
        assertThat(seen).allMatch(ids -> Math.abs(ids.getFirst() % 100 - 10) <= 3).as("가까운 묶음 안에서만");
    }
}
