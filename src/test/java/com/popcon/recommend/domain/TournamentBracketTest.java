package com.popcon.recommend.domain;

import com.popcon.recommend.domain.TournamentBracket.Pick;
import com.popcon.recommend.domain.TournamentBracket.State;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** [R-08] 취향 월드컵 대진 계산 */
class TournamentBracketTest {

    private static final List<Long> SEEDS = List.of(11L, 12L, 13L, 14L, 15L, 16L, 17L, 18L);

    @Test
    void 처음에는_8강_1경기() {
        State state = TournamentBracket.current(SEEDS, List.of());

        assertThat(state.roundSize()).isEqualTo(8);
        assertThat(state.matchNo()).isEqualTo(1);
        assertThat(state.totalMatches()).isEqualTo(4);
        assertThat(state.leftEventId()).isEqualTo(11L);
        assertThat(state.rightEventId()).isEqualTo(12L);
        assertThat(state.finished()).isFalse();
    }

    @Test
    void 앞_강_승자끼리_다음_강을_치르고_결승_뒤_우승이_정해진다() {
        List<Pick> picks = new ArrayList<>();
        // 8강: 왼쪽만 고름 → 11, 13, 15, 17
        for (int match = 1; match <= 4; match++) {
            State s = TournamentBracket.current(SEEDS, picks);
            picks.add(TournamentBracket.validate(s, 8, match, s.leftEventId()));
        }
        State semi = TournamentBracket.current(SEEDS, picks);
        assertThat(semi.roundSize()).isEqualTo(4);
        assertThat(semi.leftEventId()).isEqualTo(11L);
        assertThat(semi.rightEventId()).isEqualTo(13L);

        picks.add(TournamentBracket.validate(semi, 4, 1, 13L));
        State semi2 = TournamentBracket.current(SEEDS, picks);
        picks.add(TournamentBracket.validate(semi2, 4, 2, 17L));

        State fin = TournamentBracket.current(SEEDS, picks);
        assertThat(fin.roundSize()).isEqualTo(2);
        assertThat(fin.leftEventId()).isEqualTo(13L);
        assertThat(fin.rightEventId()).isEqualTo(17L);

        picks.add(TournamentBracket.validate(fin, 2, 1, 17L));
        State done = TournamentBracket.current(SEEDS, picks);
        assertThat(done.finished()).isTrue();
        assertThat(done.winnerEventId()).isEqualTo(17L);
        assertThat(picks).hasSize(7);
    }

    @Test
    void 지금_경기가_아니거나_후보가_아니면_거절() {
        State state = TournamentBracket.current(SEEDS, List.of());

        assertThatThrownBy(() -> TournamentBracket.validate(state, 8, 2, 13L))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> TournamentBracket.validate(state, 8, 1, 13L))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 후보_수가_2의_거듭제곱이_아니면_오류() {
        assertThatThrownBy(() -> TournamentBracket.current(List.of(1L, 2L, 3L), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
