package com.popcon.recommend.domain;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * [R-01] 한 회원의 취향 점수 묶음 (카테고리 / 장르 / 시·도). 관심사·행동·월드컵 결과를 합친 값이다.
 * 계산만 하고 저장하지 않는다.
 */
public class TasteProfile {

    public static final String CATEGORY = "CATEGORY";
    public static final String GENRE = "GENRE";
    public static final String REGION = "REGION";

    private final Map<String, Double> categories = new HashMap<>();
    private final Map<String, Double> genres = new HashMap<>();
    private final Map<String, Double> regions = new HashMap<>();

    /** type이 CATEGORY / GENRE / REGION이 아니면(TAG 등) 무시한다 */
    public TasteProfile add(String type, String key, double score) {
        if (key == null || key.isBlank() || score == 0) return this;
        Map<String, Double> target = switch (type) {
            case CATEGORY -> categories;
            case GENRE -> genres;
            case REGION -> regions;
            default -> null;
        };
        if (target != null) target.merge(key, score, Double::sum);
        return this;
    }

    public double category(String category) { return category == null ? 0 : categories.getOrDefault(category, 0.0); }
    public double genre(Integer genreId) { return genreId == null ? 0 : genres.getOrDefault(String.valueOf(genreId), 0.0); }
    public double region(String sidoCode) { return sidoCode == null ? 0 : regions.getOrDefault(sidoCode, 0.0); }

    public boolean isEmpty() {
        return categories.isEmpty() && genres.isEmpty() && regions.isEmpty();
    }

    /** 점수 높은 카테고리 순 (0점 초과만) */
    public List<String> topCategories(int limit) {
        return categories.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .sorted(Map.Entry.<String, Double>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(limit)
                .map(Map.Entry::getKey)
                .toList();
    }
}
