package com.popcon.recommend.domain;

import com.popcon.event.domain.Category;

import java.time.LocalDateTime;

/** [R] 테스트용 후보 행사 */
public final class RecommendFixtures {

    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 1, 10, 0);

    private RecommendFixtures() {
    }

    public static RecommendCandidate event(long id, Category category, long views, int approvedDaysAgo) {
        RecommendCandidate c = new RecommendCandidate();
        c.setEventId(id);
        c.setTitle("행사" + id);
        c.setCategory(category);
        c.setViewCount(views);
        c.setApprovedAt(BASE.minusDays(approvedDaysAgo));
        return c;
    }
}
