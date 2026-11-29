package com.popcon.lottery.service;

import com.popcon.lottery.dto.LotteryDtos.LotteryForm;
import com.popcon.lottery.mapper.LotteryMapper.DrawSeat;
import com.popcon.lottery.service.LotteryRules.DrawEntry;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** [L] 추첨 규칙 단위 테스트 */
class LotteryRulesTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);

    @Test
    void 저장된_상태와_시각으로_단계를_정한다() {
        LocalDateTime opens = NOW.plusHours(1);
        LocalDateTime closes = NOW.plusHours(2);
        assertThat(LotteryRules.phase("READY", opens, closes, NOW)).isEqualTo("READY");
        assertThat(LotteryRules.phase("READY", opens, closes, opens)).isEqualTo("OPEN");
        assertThat(LotteryRules.phase("READY", opens, closes, closes)).isEqualTo("CLOSED");
        assertThat(LotteryRules.phase("DRAWN", opens, closes, NOW)).isEqualTo("DRAWN");
        assertThat(LotteryRules.phase("CANCELLED", opens, closes, opens)).isEqualTo("CANCELLED");
    }

    @Test
    void 추첨_설정을_검사한다() {
        LocalDateTime show = NOW.plusDays(5);
        LotteryForm ok = new LotteryForm(NOW.plusHours(1), NOW.plusDays(1), NOW.plusDays(1), 2);
        assertThat(LotteryRules.validate(ok, NOW, show, 4)).isNull();
        assertThat(LotteryRules.validate(new LotteryForm(null, NOW, NOW, 2), NOW, show, 4)).isNotNull();
        assertThat(LotteryRules.validate(new LotteryForm(NOW.plusDays(1), NOW.plusHours(1), NOW.plusDays(2), 2),
                NOW, show, 4)).contains("응모 마감");
        assertThat(LotteryRules.validate(new LotteryForm(NOW.minusDays(2), NOW.minusDays(1), NOW.minusHours(1), 2),
                NOW, show, 4)).contains("지금 이후");
        // 결제 기한(추첨 + 24시간)이 공연 시작을 넘으면 안 된다
        assertThat(LotteryRules.validate(new LotteryForm(NOW.plusHours(1), NOW.plusDays(4), NOW.plusDays(4).plusHours(1), 2),
                NOW, show, 4)).contains("결제 기한");
        assertThat(LotteryRules.validate(new LotteryForm(NOW.plusHours(1), NOW.plusDays(1), NOW.plusDays(1), 3),
                NOW, show, 4)).contains("1~2매");
        assertThat(LotteryRules.validate(new LotteryForm(NOW.plusHours(1), NOW.plusDays(1), NOW.plusDays(1), 2),
                NOW, show, 1)).contains("1인 한도");
    }

    @Test
    void 좌석보다_응모가_많으면_좌석_수만큼만_당첨되고_좌석은_겹치지_않는다() {
        List<DrawSeat> seats = new ArrayList<>();
        for (int col = 1; col <= 10; col++) seats.add(new DrawSeat(col, 50000, 1, col));
        List<DrawEntry> entries = new ArrayList<>();
        for (long id = 1; id <= 30; id++) entries.add(new DrawEntry(id, 1000 + id, id % 2 == 0 ? 2 : 1, List.of(50000)));

        Map<Long, List<Long>> winners = LotteryRules.draw(entries, seats, new Random(42));

        Set<Long> used = new HashSet<>();
        winners.values().forEach(ids -> ids.forEach(id -> assertThat(used.add(id)).isTrue()));
        assertThat(used).hasSizeLessThanOrEqualTo(10);
        winners.forEach((entryId, ids) -> assertThat(ids).hasSize(entryId % 2 == 0 ? 2 : 1));
    }

    @Test
    void 희망_순위대로_등급을_보고_매수를_못_채우면_다음_순위로_간다() {
        List<DrawSeat> seats = List.of(new DrawSeat(1, 90000, 1, 1), new DrawSeat(2, 50000, 2, 1),
                new DrawSeat(3, 50000, 2, 2));
        DrawEntry entry = new DrawEntry(1, 1000, 2, List.of(90000, 50000));

        assertThat(LotteryRules.draw(List.of(entry), seats, new Random(1))).containsEntry(1L, List.of(2L, 3L));
    }

    @Test
    void 원하는_등급에_좌석이_없으면_낙첨이다() {
        List<DrawSeat> seats = List.of(new DrawSeat(1, 30000, 1, 1));
        DrawEntry entry = new DrawEntry(1, 1000, 1, List.of(90000));
        assertThat(LotteryRules.draw(List.of(entry), seats, new Random(1))).isEmpty();
    }

    @Test
    void 같은_줄에_붙은_좌석을_먼저_고른다() {
        List<DrawSeat> pool = List.of(new DrawSeat(1, 1, 1, 1), new DrawSeat(2, 1, 1, 3),
                new DrawSeat(3, 1, 1, 4), new DrawSeat(4, 1, 2, 1));
        assertThat(LotteryRules.pickTogether(pool, 2)).extracting(DrawSeat::seatId).containsExactly(2L, 3L);
        // 붙은 좌석이 없으면 앞에서부터
        assertThat(LotteryRules.pickTogether(List.of(new DrawSeat(1, 1, 1, 1), new DrawSeat(2, 1, 2, 5)), 2))
                .extracting(DrawSeat::seatId).containsExactly(1L, 2L);
    }

    @Test
    void 같은_시드면_같은_결과다_추첨_순서는_입력_순서와_무관하다() {
        List<DrawSeat> seats = List.of(new DrawSeat(1, 1, 1, 1), new DrawSeat(2, 1, 1, 2));
        List<DrawEntry> entries = List.of(new DrawEntry(1, 1, 1, List.of(1)), new DrawEntry(2, 2, 1, List.of(1)),
                new DrawEntry(3, 3, 1, List.of(1)));
        List<DrawEntry> reversed = List.of(entries.get(2), entries.get(1), entries.get(0));
        assertThat(LotteryRules.draw(entries, seats, new Random(7)).keySet())
                .isEqualTo(LotteryRules.draw(reversed, seats, new Random(7)).keySet());
    }
}
