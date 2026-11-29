package com.popcon.recommend.domain;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * [R-01] 추천 순서 계산 (DB 없이 계산만, 단위 테스트 대상).
 * <ul>
 *   <li>취향 점수 = 카테고리 + 장르 + 시·도 점수. 같으면 조회수가 많은 순.</li>
 *   <li>[R-05] 발견 슬롯: {@code discoveryEvery}번째 자리마다(5, 10, 15 ...) 회원의 상위 카테고리 밖에서
 *       가장 최근에 승인된 행사를 넣는다. 취향에만 갇히지 않게 하려는 자리다.</li>
 *   <li>취향 정보가 하나도 없으면(새 회원) 인기순 + 발견 슬롯.</li>
 * </ul>
 * TODO(확인 필요): 발견 슬롯 후보 기준("상위 2개 카테고리 밖 + 최근 승인")은 설계서 R-05와 맞출 것.
 */
public final class RecommendationPlanner {

    /** 발견 슬롯 후보에서 뺄 상위 카테고리 수 */
    static final int TOP_CATEGORY_COUNT = 2;

    public enum Slot { TASTE, POPULAR, DISCOVERY }

    public record Planned(RecommendCandidate event, Slot slot, String reason) {}

    private RecommendationPlanner() {
    }

    public static List<Planned> plan(List<RecommendCandidate> candidates, TasteProfile profile, int limit,
                                     int discoveryEvery) {
        List<RecommendCandidate> personal = candidates.stream()
                .sorted(Comparator.comparingDouble((RecommendCandidate c) -> -totalScore(c, profile))
                        .thenComparing(RecommendCandidate::getViewCount, Comparator.reverseOrder())
                        .thenComparing(RecommendCandidate::getEventId, Comparator.reverseOrder()))
                .toList();

        Set<String> top = new HashSet<>(profile.topCategories(TOP_CATEGORY_COUNT));
        List<RecommendCandidate> discovery = candidates.stream()
                .filter(c -> c.getCategory() == null || !top.contains(c.getCategory().name()))
                .sorted(Comparator.comparing(RecommendCandidate::getApprovedAt,
                                Comparator.nullsLast(Comparator.<LocalDateTime>reverseOrder()))
                        .thenComparing(RecommendCandidate::getEventId, Comparator.reverseOrder()))
                .toList();

        List<Planned> result = new ArrayList<>();
        Set<Long> used = new HashSet<>();
        Iterator<RecommendCandidate> personalIt = personal.iterator();
        Iterator<RecommendCandidate> discoveryIt = discovery.iterator();
        while (result.size() < limit && used.size() < candidates.size()) {
            boolean discoverySlot = discoveryEvery > 0 && (result.size() + 1) % discoveryEvery == 0;
            RecommendCandidate next = null;
            if (discoverySlot) {
                next = nextUnused(discoveryIt, used);
                if (next != null) {
                    result.add(new Planned(next, Slot.DISCOVERY, "새로운 취향을 발견해 보세요"));
                    continue;
                }
            }
            next = nextUnused(personalIt, used);
            if (next == null) next = nextUnused(discoveryIt, used);
            if (next == null) break;
            double taste = tasteScore(next, profile);
            result.add(taste > 0
                    ? new Planned(next, Slot.TASTE, reason(next, profile))
                    : new Planned(next, Slot.POPULAR, "지금 인기 있는 행사예요"));
        }
        return result;
    }

    /** 관심사·행동·월드컵에서 온 점수 (인기 가중치 제외) */
    static double tasteScore(RecommendCandidate c, TasteProfile profile) {
        String category = c.getCategory() == null ? null : c.getCategory().name();
        return profile.category(category) + profile.genre(c.getGenreId()) + profile.region(c.getSidoCode());
    }

    static double totalScore(RecommendCandidate c, TasteProfile profile) {
        return tasteScore(c, profile) + Math.log1p(Math.max(0, c.getViewCount())) * TasteWeights.POPULARITY;
    }

    /** 가장 크게 기여한 항목으로 이유 문구를 고른다 */
    static String reason(RecommendCandidate c, TasteProfile profile) {
        double category = profile.category(c.getCategory() == null ? null : c.getCategory().name());
        double genre = profile.genre(c.getGenreId());
        double region = profile.region(c.getSidoCode());
        if (genre > 0 && genre >= category && genre >= region && c.getGenreName() != null) {
            return "좋아하는 " + c.getGenreName() + " 장르예요";
        }
        if (region > category && c.getSidoName() != null) {
            return "관심 지역 " + c.getSidoName() + " 행사예요";
        }
        if (category > 0 && c.getCategory() != null) {
            return "좋아하는 " + c.getCategory().getLabel() + " 취향이에요";
        }
        return "취향과 비슷한 행사예요";
    }

    private static RecommendCandidate nextUnused(Iterator<RecommendCandidate> it, Set<Long> used) {
        while (it.hasNext()) {
            RecommendCandidate c = it.next();
            if (used.add(c.getEventId())) return c;
        }
        return null;
    }
}
