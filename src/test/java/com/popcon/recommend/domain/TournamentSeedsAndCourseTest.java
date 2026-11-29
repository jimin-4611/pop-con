package com.popcon.recommend.domain;

import com.popcon.event.domain.Category;
import com.popcon.recommend.domain.CoursePlanner.Point;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.popcon.recommend.domain.RecommendFixtures.event;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** [R-08] 월드컵 후보 고르기, [R-06] 코스 순서 */
class TournamentSeedsAndCourseTest {

    @Test
    void 카테고리를_돌아가며_뽑아_여러_취향이_섞인다() {
        List<RecommendCandidate> pool = new ArrayList<>();
        for (int i = 1; i <= 10; i++) pool.add(event(i, Category.PERFORMANCE, 100 - i, 0));
        pool.add(event(20, Category.MOVIE, 5, 0));
        pool.add(event(21, Category.POPUP, 4, 0));

        List<Long> seeds = TournamentSeeds.pick(pool, 8, new Random(1));

        assertThat(seeds).hasSize(8).doesNotHaveDuplicates().contains(20L, 21L);
    }

    @Test
    void 후보가_모자라면_빈_목록() {
        List<RecommendCandidate> pool = List.of(event(1, Category.MOVIE, 1, 0), event(2, Category.POPUP, 1, 0));

        assertThat(TournamentSeeds.pick(pool, 8, new Random(1))).isEmpty();
    }

    record P(String name, Point point) implements CoursePlanner.Located {}

    @Test
    void 코스는_가까운_곳부터_이어서_고른다() {
        Point start = new Point(37.5446, 127.0559); // 성수
        P far = new P("far", new Point(37.5546, 127.0559));
        P near = new P("near", new Point(37.5456, 127.0559));
        P mid = new P("mid", new Point(37.5501, 127.0559));

        List<CoursePlanner.Stop<P>> course = CoursePlanner.order(start, List.of(far, near, mid), 3);

        assertThat(course).extracting(s -> s.item().name()).containsExactly("near", "mid", "far");
        assertThat(course.get(0).legMeters()).isBetween(100, 120); // 위도 0.001도 ≈ 111m
    }

    @Test
    void 하버사인_거리와_검색_상자() {
        double d = CoursePlanner.distanceMeters(new Point(37.0, 127.0), new Point(37.018, 127.0));
        assertThat(d).isCloseTo(2001, within(5.0));
        assertThat(CoursePlanner.latDelta(2000)).isCloseTo(0.018, within(0.0005));
        assertThat(CoursePlanner.lngDelta(2000, 37.0)).isGreaterThan(CoursePlanner.latDelta(2000));
    }
}
