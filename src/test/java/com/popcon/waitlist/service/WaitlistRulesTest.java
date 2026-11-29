package com.popcon.waitlist.service;

import com.popcon.waitlist.dto.WaitlistDtos.Tier;
import com.popcon.waitlist.mapper.WaitlistMapper.TierCount;
import com.popcon.waitlist.service.WaitlistRules.SeatCandidate;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** [W-01][W-03][W-07] 대기열 규칙 단위 테스트 */
class WaitlistRulesTest {

    @Test
    void 선택_가능도_선점도_없어야_매진이다_구매권_좌석은_매진을_막지_않는다() {
        assertThat(WaitlistRules.tier(new TierCount(50000, 10, 0, 0, 3)).soldOut()).isTrue();
        assertThat(WaitlistRules.tier(new TierCount(50000, 10, 1, 0, 0)).soldOut()).isFalse();
        assertThat(WaitlistRules.tier(new TierCount(50000, 10, 0, 2, 0)).soldOut()).isFalse();
    }

    @Test
    void 선점_중_좌석이_있으면_결제_진행_중으로_안내하고_대기를_받지_않는다() {
        Tier holding = WaitlistRules.tier(new TierCount(50000, 10, 0, 2, 0));
        assertThat(WaitlistRules.soldOutBlockReason(List.of(holding))).contains("결제 진행 중 2석");
    }

    @Test
    void 남은_좌석이_있으면_바로_예매하라고_안내한다() {
        Tier open = WaitlistRules.tier(new TierCount(30000, 10, 3, 1, 0));
        Tier soldOut = WaitlistRules.tier(new TierCount(50000, 10, 0, 0, 0));
        assertThat(WaitlistRules.soldOutBlockReason(List.of(soldOut, open))).contains("3석");
        assertThat(WaitlistRules.soldOutBlockReason(List.of(soldOut))).isNull();
        assertThat(WaitlistRules.soldOutBlockReason(List.of())).isNotNull();
    }

    @Test
    void 원하는_등급으로_매수를_다_채울_때만_좌석을_고른다() {
        List<SeatCandidate> seats = List.of(new SeatCandidate(12, 30000), new SeatCandidate(11, 50000),
                new SeatCandidate(13, 30000));
        assertThat(WaitlistRules.pickSeats(seats, Set.of(30000), 2)).containsExactly(12L, 13L);
        assertThat(WaitlistRules.pickSeats(seats, Set.of(50000), 2)).isNull();
        assertThat(WaitlistRules.pickSeats(seats, Set.of(), 3)).containsExactly(11L, 12L, 13L);
        assertThat(WaitlistRules.pickSeats(seats, Set.of(), 0)).isNull();
    }

    @Test
    void 밤_11시부터_아침_8시_전까지_발급분은_제재에서_뺀다() {
        assertThat(WaitlistRules.isSanctionExcludedHour(23)).isTrue();
        assertThat(WaitlistRules.isSanctionExcludedHour(0)).isTrue();
        assertThat(WaitlistRules.isSanctionExcludedHour(7)).isTrue();
        assertThat(WaitlistRules.isSanctionExcludedHour(8)).isFalse();
        assertThat(WaitlistRules.isSanctionExcludedHour(22)).isFalse();
    }

    @Test
    void 만료_15회부터_제재한다() {
        assertThat(WaitlistRules.shouldBan(14)).isFalse();
        assertThat(WaitlistRules.shouldBan(15)).isTrue();
    }
}
