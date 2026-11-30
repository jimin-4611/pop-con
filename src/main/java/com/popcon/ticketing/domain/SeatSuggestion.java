package com.popcon.ticketing.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;

/**
 * [T-06] 선점에 실패한 회원에게 권할 대체 좌석. 같은 줄에서 칸이 붙은 좌석 묶음을 찾고
 * (원래 고른 자리에 가까운 묶음 우선), 없으면 가까운 좌석을 매수만큼 고른다.
 * 같은 좌석에서 진 사람들이 모두 같은 대안으로 다시 몰리지 않게, 가장 가까운 몇 묶음 중 하나를 무작위로 권한다.
 */
public final class SeatSuggestion {
    /** 무작위로 고를 가까운 묶음 수 */
    static final int SPREAD = 5;

    private SeatSuggestion() {}

    private record Block(List<SeatPosition> seats, double distance) {}

    /**
     * @param candidates 빈 좌석 후보 (가까운 순이 아니어도 된다)
     * @param exclude    권하지 않을 좌석 (방금 실패한 좌석)
     * @param count      매수
     * @param row        기준 줄 (원래 고른 좌석들의 평균)
     * @param column     기준 칸
     * @return 좌석 ID 오름차순. 매수만큼 찾지 못하면 빈 목록
     */
    public static List<Long> pick(List<SeatPosition> candidates, Set<Long> exclude, int count,
                                  double row, double column, RandomGenerator random) {
        if (count < 1) return List.of();
        List<SeatPosition> free = candidates.stream()
                .filter(seat -> !exclude.contains(seat.seatId()))
                .sorted(Comparator.comparingDouble((SeatPosition seat) -> distance(seat, row, column))
                        .thenComparingLong(SeatPosition::seatId))
                .toList();
        if (free.size() < count) return List.of();

        List<Block> blocks = new ArrayList<>();
        Map<Integer, List<SeatPosition>> rows = free.stream()
                .collect(Collectors.groupingBy(SeatPosition::gridRow, TreeMap::new, Collectors.toList()));
        for (List<SeatPosition> line : rows.values()) {
            List<SeatPosition> sorted = line.stream().sorted(Comparator.comparingInt(SeatPosition::gridColumn)).toList();
            for (int start = 0; start + count <= sorted.size(); start++) {
                List<SeatPosition> block = sorted.subList(start, start + count);
                if (!adjacentSamePrice(block)) continue;
                blocks.add(new Block(block, block.stream().mapToDouble(seat -> distance(seat, row, column)).average().orElseThrow()));
            }
        }
        List<SeatPosition> chosen;
        if (blocks.isEmpty()) {
            chosen = free.subList(0, count);
        } else {
            blocks.sort(Comparator.comparingDouble(Block::distance));
            chosen = blocks.get(random.nextInt(Math.min(SPREAD, blocks.size()))).seats();
        }
        List<Long> ids = new ArrayList<>(chosen.stream().map(SeatPosition::seatId).toList());
        ids.sort(Long::compare);
        return ids;
    }

    private static boolean adjacentSamePrice(List<SeatPosition> block) {
        for (int i = 1; i < block.size(); i++) {
            if (block.get(i).gridColumn() != block.get(i - 1).gridColumn() + 1) return false;
            if (block.get(i).price() != block.getFirst().price()) return false;
        }
        return true;
    }

    /** 줄 차이를 칸 차이보다 무겁게 본다 (옆자리보다 같은 줄이 낫다) */
    private static double distance(SeatPosition seat, double row, double column) {
        return Math.abs(seat.gridRow() - row) * 3 + Math.abs(seat.gridColumn() - column);
    }
}
