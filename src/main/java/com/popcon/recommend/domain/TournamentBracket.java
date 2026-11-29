package com.popcon.recommend.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * [R-08] 취향 월드컵 대진 계산 (DB 없이 계산만).
 * 첫 강은 후보 순서(seed)대로 두 개씩 묶는다. 다음 강은 앞 강 승자를 경기 번호 순서대로 두 개씩 묶는다.
 * 지금까지의 선택(pick)으로 "지금 치를 경기" 또는 "우승 행사"를 구한다.
 */
public final class TournamentBracket {

    public record Pick(int roundSize, int matchNo, long leftEventId, long rightEventId, long pickedEventId) {}

    /** 지금 치를 경기. 끝났으면 winnerEventId만 있다 */
    public record State(int roundSize, int matchNo, int totalMatches, Long leftEventId, Long rightEventId,
                        Long winnerEventId) {
        public boolean finished() { return winnerEventId != null; }
    }

    private TournamentBracket() {
    }

    /**
     * @param seeds 첫 강 후보 행사 ID (seed 순서). 크기는 2의 거듭제곱
     * @param picks 이 대회의 선택 전부 (순서 상관없음)
     */
    public static State current(List<Long> seeds, List<Pick> picks) {
        if (seeds.size() < 2 || Integer.bitCount(seeds.size()) != 1) {
            throw new IllegalArgumentException("후보 수는 2의 거듭제곱이어야 해요: " + seeds.size());
        }
        Map<String, Pick> byMatch = new HashMap<>();
        for (Pick p : picks) byMatch.put(key(p.roundSize(), p.matchNo()), p);

        List<Long> round = seeds;
        while (round.size() > 1) {
            int roundSize = round.size();
            List<Long> winners = new ArrayList<>();
            for (int match = 1; match <= roundSize / 2; match++) {
                long left = round.get((match - 1) * 2);
                long right = round.get((match - 1) * 2 + 1);
                Pick pick = byMatch.get(key(roundSize, match));
                if (pick == null) {
                    return new State(roundSize, match, roundSize / 2, left, right, null);
                }
                winners.add(pick.pickedEventId());
            }
            round = winners;
        }
        return new State(1, 0, 0, null, null, round.get(0));
    }

    /**
     * 이번 선택이 지금 경기에 맞는지 본다.
     * @throws IllegalStateException 이미 끝났거나 지금 경기가 아니거나, 두 후보 중 하나가 아닐 때
     */
    public static Pick validate(State state, int roundSize, int matchNo, long pickedEventId) {
        if (state.finished()) throw new IllegalStateException("이미 끝난 월드컵이에요.");
        if (state.roundSize() != roundSize || state.matchNo() != matchNo) {
            throw new IllegalStateException("지금 경기가 아니에요. 화면을 새로고침해 주세요.");
        }
        if (pickedEventId != state.leftEventId() && pickedEventId != state.rightEventId()) {
            throw new IllegalStateException("이번 경기 후보가 아니에요.");
        }
        return new Pick(roundSize, matchNo, state.leftEventId(), state.rightEventId(), pickedEventId);
    }

    private static String key(int roundSize, int matchNo) {
        return roundSize + ":" + matchNo;
    }
}
