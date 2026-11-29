package com.popcon.recommend.domain;

import com.popcon.event.domain.Category;
import com.popcon.recommend.domain.RecommendationPlanner.Planned;
import com.popcon.recommend.domain.RecommendationPlanner.Slot;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.popcon.recommend.domain.RecommendFixtures.event;
import static org.assertj.core.api.Assertions.assertThat;

/** [R-01][R-05] 추천 순서·발견 슬롯 */
class RecommendationPlannerTest {

    @Test
    void 다섯_번째_자리마다_상위_카테고리_밖의_새_행사가_들어간다() {
        List<RecommendCandidate> candidates = new ArrayList<>();
        for (int i = 1; i <= 10; i++) candidates.add(event(i, Category.PERFORMANCE, 100 - i, 30));
        candidates.add(event(101, Category.EXHIBITION, 1, 5));   // 더 오래된 발견 후보
        candidates.add(event(102, Category.POPUP, 0, 1));        // 가장 최근 승인
        TasteProfile profile = new TasteProfile().add(TasteProfile.CATEGORY, "PERFORMANCE", 5);

        List<Planned> plan = RecommendationPlanner.plan(candidates, profile, 10, 5);

        assertThat(plan).hasSize(10);
        assertThat(plan.get(4).slot()).isEqualTo(Slot.DISCOVERY);
        assertThat(plan.get(4).event().getEventId()).isEqualTo(102L);
        assertThat(plan.get(9).slot()).isEqualTo(Slot.DISCOVERY);
        assertThat(plan.get(9).event().getEventId()).isEqualTo(101L);
        assertThat(plan.subList(0, 4)).allMatch(p -> p.slot() == Slot.TASTE);
        assertThat(plan.get(0).event().getEventId()).isEqualTo(1L); // 같은 점수면 조회수 순
        assertThat(plan.get(0).reason()).contains("공연");
    }

    @Test
    void 같은_행사는_두_번_나오지_않는다() {
        List<RecommendCandidate> candidates = List.of(
                event(1, Category.PERFORMANCE, 10, 3), event(2, Category.MOVIE, 9, 2), event(3, Category.POPUP, 8, 1));

        List<Planned> plan = RecommendationPlanner.plan(candidates, new TasteProfile(), 10, 2);

        assertThat(plan).extracting(p -> p.event().getEventId()).containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    @Test
    void 취향_정보가_없으면_인기순이고_발견_슬롯은_최근_승인_행사() {
        List<RecommendCandidate> candidates = new ArrayList<>();
        for (int i = 1; i <= 6; i++) candidates.add(event(i, Category.MOVIE, i * 10L, 10 - i));

        List<Planned> plan = RecommendationPlanner.plan(candidates, new TasteProfile(), 5, 5);

        assertThat(plan).extracting(p -> p.event().getEventId()).containsExactly(6L, 5L, 4L, 3L, 2L);
        assertThat(plan.subList(0, 4)).allMatch(p -> p.slot() == Slot.POPULAR);
        // 더 최근에 승인된 6~3번은 이미 앞자리에 쓰였으므로, 남은 것 중 가장 최근인 2번이 발견 슬롯
        assertThat(plan.get(4).slot()).isEqualTo(Slot.DISCOVERY);
    }

    @Test
    void 장르_점수가_가장_크면_장르_문구() {
        RecommendCandidate c = event(1, Category.PERFORMANCE, 0, 0);
        c.setGenreId(7);
        c.setGenreName("뮤지컬");
        TasteProfile profile = new TasteProfile()
                .add(TasteProfile.CATEGORY, "PERFORMANCE", 1)
                .add(TasteProfile.GENRE, "7", 4);

        assertThat(RecommendationPlanner.reason(c, profile)).isEqualTo("좋아하는 뮤지컬 장르예요");
    }

    @Test
    void 발견_후보가_없으면_취향_추천으로_채운다() {
        List<RecommendCandidate> candidates = new ArrayList<>();
        for (int i = 1; i <= 6; i++) candidates.add(event(i, Category.PERFORMANCE, 10 - i, 1));
        TasteProfile profile = new TasteProfile().add(TasteProfile.CATEGORY, "PERFORMANCE", 1);

        List<Planned> plan = RecommendationPlanner.plan(candidates, profile, 6, 5);

        assertThat(plan).hasSize(6).allMatch(p -> p.slot() == Slot.TASTE);
    }
}
